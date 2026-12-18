import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.time.*;
import java.time.format.*;
import java.util.HashSet;
import java.util.Set;
import java.awt.AWTException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;

public class Main {
    private static final Path DATA_FILE = Path.of("tasks.txt");
    private static final Path CHECK_FILE = Path.of("last-check.txt");
    private static final List<Task> tasks = new ArrayList<>();
    private static final Set<String> reminded = new HashSet<>();
    private static TrayIcon trayIcon;

    public static void main(String[] args) {
        try {
            initialize();
            load();
        } catch (IOException | SQLException | IllegalArgumentException e) {
            System.err.println("Не удалось прочитать задачи: " + e.getMessage());
            return;
        }

        boolean background = args.length > 0 && args[0].equals("--background");
        if (background) {
            if (!SystemTray.isSupported()) {
                System.err.println("Системные уведомления недоступны.");
                return;
            }
            try {
                startTray();
            } catch (AWTException e) {
                System.err.println("Не удалось запустить значок уведомлений: " + e.getMessage());
                return;
            }
        }

        Thread reminderThread = new Thread(Main::watchReminders);
        reminderThread.setDaemon(true);
        reminderThread.start();

        if (background) {
            try {
                Thread.currentThread().join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return;
        }

        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.println("\n1. Показать задачи  2. Добавить  3. Изменить статус  4. Удалить  0. Выход");
            String choice = scanner.nextLine().trim();
            if (choice.equals("0")) return;
            try {
                switch (choice) {
                    case "1" -> { load(); show(); }
                    case "2" -> add(scanner);
                    case "3" -> changeStatus(scanner);
                    case "4" -> delete(scanner);
                    default -> System.out.println("Выберите пункт меню от 0 до 4.");
                }
            } catch (SQLException e) {
                System.err.println("Не удалось сохранить изменения: " + e.getMessage());
            }
        }
    }

    private static synchronized void show() {
        if (tasks.isEmpty()) System.out.println("Задач пока нет.");
        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            System.out.printf("%d. [%s] %s %s%n", i + 1, task.checked() ? "x" : " ", task.title, task.schedule + task.dateLabel());
        }
    }

    private static synchronized void add(Scanner scanner) throws SQLException {
        System.out.print("Название задачи: ");
        String title = scanner.nextLine().trim();
        if (title.isEmpty() || title.contains("\t") || title.contains("\n")) {
            System.out.println("Введите непустое название без табуляции.");
            return;
        }
        System.out.print("Расписание: 1 — нет, 2 — дата, 3 — день недели, 4 — число месяца: ");
        String kind = scanner.nextLine().trim();
        String schedule;
        try {
            schedule = switch (kind) {
                case "1" -> "";
                case "2" -> {
                    System.out.print("Дата (ГГГГ-ММ-ДД): ");
                    yield "D:" + LocalDate.parse(scanner.nextLine().trim());
                }
                case "3" -> {
                    System.out.print("День недели (1=понедельник, 7=воскресенье): ");
                    yield "W:" + DayOfWeek.of(Integer.parseInt(scanner.nextLine().trim())).getValue();
                }
                case "4" -> {
                    System.out.print("Число месяца (1–31): ");
                    int day = Integer.parseInt(scanner.nextLine().trim());
                    if (day < 1 || day > 31) throw new IllegalArgumentException();
                    yield "M:" + day;
                }
                default -> throw new IllegalArgumentException();
            };
            if (!schedule.isEmpty()) {
                System.out.print("Время (ЧЧ:ММ): ");
                schedule += ":" + LocalTime.parse(scanner.nextLine().trim(), DateTimeFormatter.ofPattern("HH:mm"));
            }
        } catch (DateTimeException | IllegalArgumentException e) {
            System.out.println("Некорректная дата, день или время.");
            return;
        }
        try (Connection db = connect()) {
            insert(db, title, schedule, false);
        }
        load();
    }

    private static synchronized void changeStatus(Scanner scanner) throws SQLException {
        load();
        int index = readIndex(scanner);
        if (index < 0) return;
        Task task = tasks.get(index);
        if (task.recurring()) {
            try (Connection db = connect()) {
                writeOccurrence(db, task.id, task.occurrence(), !task.checked());
            }
        } else {
            execute("UPDATE tasks SET completed = NOT completed WHERE task_id=? AND user_id=?", task.id);
        }
        load();
    }

    private static synchronized void delete(Scanner scanner) throws SQLException {
        load();
        int index = readIndex(scanner);
        if (index < 0) return;
        execute("DELETE FROM tasks WHERE task_id=? AND user_id=?", tasks.get(index).id);
        load();
    }

    private static int readIndex(Scanner scanner) {
        show();
        System.out.print("Номер задачи: ");
        try {
            int index = Integer.parseInt(scanner.nextLine().trim()) - 1;
            if (index >= 0 && index < tasks.size()) return index;
        } catch (NumberFormatException ignored) {
            // Invalid input is reported below.
        }
        System.out.println("Такой задачи нет.");
        return -1;
    }

    private static final Properties config = new Properties();
    private static long userId;

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/napominalka", config);
    }

    private static void initialize() throws IOException, SQLException {
        try (var input = Files.newInputStream(Path.of("db.properties"))) {
            config.load(input);
        }
        try (Connection db = connect()) {
            db.setAutoCommit(false);
            String name = System.getProperty("user.name");
            try (var create = db.prepareStatement("INSERT INTO users(username) VALUES (?) ON CONFLICT DO NOTHING")) {
                create.setString(1, name);
                create.executeUpdate();
            }
            boolean imported;
            try (var find = db.prepareStatement("SELECT user_id, imported FROM users WHERE username=? FOR UPDATE")) {
                find.setString(1, name);
                try (var rows = find.executeQuery()) {
                    rows.next();
                    userId = rows.getLong(1);
                    imported = rows.getBoolean(2);
                }
            }
            if (!imported) {
                if (Files.exists(DATA_FILE)) {
                    for (String line : Files.readAllLines(DATA_FILE)) {
                        String[] fields = line.split("\t", 3);
                        if (fields.length < 2 || !fields[0].matches("[01]") || fields[1].isBlank())
                            throw new IllegalArgumentException("Повреждён tasks.txt");
                        insert(db, fields[1], fields.length == 3 ? fields[2] : "", fields[0].equals("1"));
                    }
                }
                try (var mark = db.prepareStatement("UPDATE users SET imported=true WHERE user_id=?")) {
                    mark.setLong(1, userId);
                    mark.executeUpdate();
                }
            }
            db.commit();
        }
    }

    private static void insert(Connection db, String title, String schedule, boolean done) throws SQLException {
        Task task = new Task(0, title, done, schedule, new HashSet<>());
        if (!schedule.isEmpty()) nextEvent(schedule, LocalDateTime.now());
        String sql = "INSERT INTO tasks(user_id,note,schedule,completed) VALUES (?,?,?,?) RETURNING task_id";
        try (var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            stmt.setString(2, title);
            stmt.setString(3, schedule);
            stmt.setBoolean(4, done && !task.recurring());
            try (var rows = stmt.executeQuery()) {
                rows.next();
                if (done && task.recurring()) writeOccurrence(db, rows.getLong(1), task.occurrence(), true);
            }
        }
    }

    private static void execute(String sql, long id) throws SQLException {
        try (Connection db = connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, id);
            stmt.setLong(2, userId);
            stmt.executeUpdate();
        }
    }

    private static void writeOccurrence(Connection db, long id, LocalDate date, boolean checked) throws SQLException {
        String sql = checked
                ? "INSERT INTO task_completions(occurrence_date,task_id) SELECT ?,task_id FROM tasks WHERE task_id=? AND user_id=? ON CONFLICT DO NOTHING"
                : "DELETE FROM task_completions WHERE occurrence_date=? AND task_id IN (SELECT task_id FROM tasks WHERE task_id=? AND user_id=?)";
        try (var stmt = db.prepareStatement(sql)) {
            stmt.setObject(1, date);
            stmt.setLong(2, id);
            stmt.setLong(3, userId);
            stmt.executeUpdate();
        }
    }

    private static void load() throws SQLException {
        List<Task> loaded = new ArrayList<>();
        String sql = "SELECT t.task_id,note,completed,schedule,occurrence_date FROM tasks t "
                + "LEFT JOIN task_completions USING(task_id) WHERE user_id=? ORDER BY t.task_id";
        try (Connection db = connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, userId);
            try (var rows = stmt.executeQuery()) {
                Task current = null;
                while (rows.next()) {
                    long id = rows.getLong(1);
                    if (current == null || current.id != id) {
                        current = new Task(id, rows.getString(2), rows.getBoolean(3), rows.getString(4), new HashSet<>());
                        loaded.add(current);
                    }
                    LocalDate date = rows.getObject(5, LocalDate.class);
                    if (date != null) current.dates.add(date);
                }
            }
        }
        tasks.clear();
        tasks.addAll(loaded);
    }

    private static void watchReminders() {
        LocalDateTime previousCheck = readLastCheck();
        while (true) {
            LocalDateTime now = LocalDateTime.now();
            synchronized (Main.class) {
                if (trayIcon != null) {
                    try {
                        load();
                    } catch (SQLException | IllegalArgumentException e) {
                        System.err.println("Не удалось обновить задачи: " + e.getMessage());
                    }
                }
                for (Task task : tasks) {
                    if (task.done || task.schedule.isEmpty()) continue;
                    LocalDateTime missed = nextEvent(task.schedule, previousCheck);
                    while (missed.isAfter(previousCheck) && !missed.isAfter(now)) {
                        if (!task.dates.contains(missed.toLocalDate())) notifyUser("Пропущенная задача", task.title + " — " + missed);
                        if (task.schedule.startsWith("D:")) break;
                        missed = nextEvent(task.schedule, missed.plusSeconds(1));
                    }
                    LocalDateTime event = nextEvent(task.schedule, now);
                    if (task.dates.contains(event.toLocalDate())) continue;
                    String key = task.id + ":" + event;
                    if (!now.isBefore(event.minusMinutes(90)) && now.isBefore(event) && reminded.add(key)) {
                        notifyUser("Напоминание о задаче", task.title + " в " + event.toLocalTime());
                    }
                }
                try {
                    Files.writeString(CHECK_FILE, now.toString(), StandardCharsets.UTF_8);
                    previousCheck = now;
                } catch (IOException e) {
                    System.err.println("Не удалось сохранить время проверки: " + e.getMessage());
                }
            }
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static LocalDateTime readLastCheck() {
        try {
            if (Files.exists(CHECK_FILE)) {
                return LocalDateTime.parse(Files.readString(CHECK_FILE, StandardCharsets.UTF_8).trim());
            }
        } catch (IOException | DateTimeParseException e) {
            System.err.println("Не удалось прочитать время последней проверки: " + e.getMessage());
        }
        return LocalDateTime.now();
    }

    private static void notifyUser(String title, String message) {
        System.out.println("\n" + title + ": " + message);
        if (trayIcon != null) trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO);
    }

    private static void startTray() throws AWTException {
        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = icon.createGraphics();
        graphics.setColor(new Color(38, 107, 185));
        graphics.fillOval(1, 1, 14, 14);
        graphics.setColor(Color.WHITE);
        graphics.drawLine(4, 8, 7, 11);
        graphics.drawLine(7, 11, 12, 5);
        graphics.dispose();
        PopupMenu menu = new PopupMenu();
        MenuItem exit = new MenuItem("Выход");
        exit.addActionListener(event -> System.exit(0));
        menu.add(exit);
        trayIcon = new TrayIcon(icon, "Учёт задач", menu);
        trayIcon.setImageAutoSize(true);
        SystemTray.getSystemTray().add(trayIcon);
    }

    private static LocalDateTime nextEvent(String schedule, LocalDateTime now) {
        String[] parts = schedule.split(":", 4);
        LocalTime time = LocalTime.parse(parts[2] + ":" + parts[3]);
        if (parts[0].equals("D")) return LocalDate.parse(parts[1]).atTime(time);
        for (int i = 0; i <= 62; i++) {
            LocalDate day = now.toLocalDate().plusDays(i);
            boolean matches = parts[0].equals("W")
                    ? day.getDayOfWeek().getValue() == Integer.parseInt(parts[1])
                    : day.getDayOfMonth() == Integer.parseInt(parts[1]);
            if (matches && day.atTime(time).isAfter(now)) return day.atTime(time);
        }
        return now.plusMonths(2);
    }

    private record Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates) {
        boolean recurring() {
            return schedule.startsWith("W:") || schedule.startsWith("M:");
        }

        LocalDate occurrence() {
            return nextEvent(schedule, LocalDate.now().atStartOfDay().minusNanos(1)).toLocalDate();
        }

        boolean checked() {
            return recurring() ? dates.contains(occurrence()) : done;
        }

        String dateLabel() {
            return recurring() ? " (" + occurrence() + ")" : "";
        }
    }
}
