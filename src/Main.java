import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
            load();
        } catch (IOException | IllegalArgumentException e) {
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
                    case "1" -> show();
                    case "2" -> add(scanner);
                    case "3" -> changeStatus(scanner);
                    case "4" -> delete(scanner);
                    default -> System.out.println("Выберите пункт меню от 0 до 4.");
                }
            } catch (IOException e) {
                System.err.println("Не удалось сохранить изменения: " + e.getMessage());
            }
        }
    }

    private static synchronized void show() {
        if (tasks.isEmpty()) System.out.println("Задач пока нет.");
        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            System.out.printf("%d. [%s] %s %s%n", i + 1, task.done ? "x" : " ", task.title, task.schedule);
        }
    }

    private static synchronized void add(Scanner scanner) throws IOException {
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
        } catch (DateTimeException | NumberFormatException e) {
            System.out.println("Некорректная дата, день или время.");
            return;
        }
        List<Task> updated = new ArrayList<>(tasks);
        updated.add(new Task(title, false, schedule));
        save(updated);
        tasks.add(new Task(title, false, schedule));
    }

    private static synchronized void changeStatus(Scanner scanner) throws IOException {
        int index = readIndex(scanner);
        if (index < 0) return;
        List<Task> updated = new ArrayList<>(tasks);
        Task old = tasks.get(index);
        updated.set(index, new Task(old.title, !old.done, old.schedule));
        save(updated);
        tasks.set(index, updated.get(index));
    }

    private static synchronized void delete(Scanner scanner) throws IOException {
        int index = readIndex(scanner);
        if (index < 0) return;
        List<Task> updated = new ArrayList<>(tasks);
        updated.remove(index);
        save(updated);
        tasks.remove(index);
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

    private static void load() throws IOException {
        if (!Files.exists(DATA_FILE)) {
            tasks.clear();
            return;
        }
        List<Task> loaded = new ArrayList<>();
        for (String line : Files.readAllLines(DATA_FILE, StandardCharsets.UTF_8)) {
            String[] parts = line.split("\t", 3);
            if (parts.length < 2 || !(parts[0].equals("0") || parts[0].equals("1")) || parts[1].isBlank()) {
                throw new IllegalArgumentException("повреждён файл tasks.txt");
            }
            String schedule = parts.length == 3 ? parts[2] : "";
            if (!schedule.isEmpty()) nextEvent(schedule, LocalDateTime.now());
            loaded.add(new Task(parts[1], parts[0].equals("1"), schedule));
        }
        tasks.clear();
        tasks.addAll(loaded);
    }

    private static void save(List<Task> updated) throws IOException {
        Path temporary = Path.of("tasks.txt.tmp");
        List<String> lines = new ArrayList<>();
        for (Task task : updated) lines.add((task.done ? "1" : "0") + "\t" + task.title + "\t" + task.schedule);
        Files.write(temporary, lines, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, DATA_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temporary, DATA_FILE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void watchReminders() {
        LocalDateTime previousCheck = readLastCheck();
        while (true) {
            LocalDateTime now = LocalDateTime.now();
            synchronized (Main.class) {
                if (trayIcon != null) {
                    try {
                        load();
                    } catch (IOException | IllegalArgumentException e) {
                        System.err.println("Не удалось обновить задачи: " + e.getMessage());
                    }
                }
                for (Task task : tasks) {
                    if (task.done || task.schedule.isEmpty()) continue;
                    LocalDateTime missed = nextEvent(task.schedule, previousCheck.minusSeconds(1));
                    while (missed.isAfter(previousCheck) && !missed.isAfter(now)) {
                        notifyUser("Пропущенная задача", task.title + " — " + missed);
                        if (task.schedule.startsWith("D:")) break;
                        missed = nextEvent(task.schedule, missed.plusSeconds(1));
                    }
                    LocalDateTime event = nextEvent(task.schedule, now);
                    String key = task.title + event;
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

    private record Task(String title, boolean done, String schedule) { }
}
