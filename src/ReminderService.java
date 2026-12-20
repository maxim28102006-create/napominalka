import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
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

public final class ReminderService {
    private static final Path CHECK_FILE = Path.of("last-check.txt");
    private final Set<String> reminded = new HashSet<>();
    private TrayIcon trayIcon;
    private final TaskService service;

    private java.util.function.BiConsumer<Long, LocalDate> onReminder = (id, date) -> {};

    public void onUndatedReminder(java.util.function.BiConsumer<Long, LocalDate> listener) {
        onReminder = listener;
    }

    public ReminderService(TaskService service) {
        this.service = service;
    }

    public void watchReminders() {
        LocalDateTime previousCheck = readLastCheck();
        while (true) {
            LocalDateTime now = LocalDateTime.now();
            try {
                for (Task task : service.list()) {
                    if (task.done()) continue;
                    if (task.schedule().isEmpty()) {
                        checkUndated(task, now);
                        continue;
                    }
                    LocalDateTime missed = Task.nextEvent(task.schedule(), previousCheck);
                    while (missed.isAfter(previousCheck) && !missed.isAfter(now)) {
                        if (!task.recurring() || !task.dates().contains(missed.toLocalDate())) notifyUser("Пропущенная задача", task.title() + " — " + missed);
                        if (task.schedule().startsWith("D:")) break;
                        missed = Task.nextEvent(task.schedule(), missed.plusSeconds(1));
                    }
                    LocalDateTime event = Task.nextEvent(task.schedule(), now);
                    if (task.recurring() && task.dates().contains(event.toLocalDate())) continue;
                    String key = task.id() + ":" + event;
                    if (!now.isBefore(event.minusMinutes(90)) && now.isBefore(event) && reminded.add(key)) {
                        notifyUser("Напоминание о задаче", task.title() + " в " + event.toLocalTime());
                    }
                }
                saveLastCheck(now);
                previousCheck = now;
            } catch (SQLException | IOException e) {
                System.err.println("Ошибка проверки задач: " + e.getMessage());
            }
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    static Set<Integer> reminderDays(long taskId, YearMonth month) {
        long seed = taskId * 31 + month.getLong(java.time.temporal.ChronoField.PROLEPTIC_MONTH);
        var random = new java.util.SplittableRandom(seed);
        int first = random.nextInt(1, 6);
        int second = first + random.nextInt(9, 12);
        int third = second + random.nextInt(9, 12);
        // Keep eight free days before the next month's earliest possible reminder.
        if (third <= month.lengthOfMonth() - 8) return Set.of(first, second, third);
        return Set.of(first, second);
    }

    private void checkUndated(Task task, LocalDateTime now) throws SQLException {
        LocalDate today = now.toLocalDate();
        if (now.toLocalTime().isBefore(LocalTime.NOON)) return;
        String key = task.id() + ":undated:" + today;
        if (reminded.contains(key) || !reminderDays(task.id(), YearMonth.from(today)).contains(today.getDayOfMonth())) return;
        if (service.claimReminder(task, today)) notifyUser("Задача без даты", task.title());
        onReminder.accept(task.id(), today);
        reminded.add(key);
    }

    private static void saveLastCheck(LocalDateTime now) throws IOException {
        Path temp = Files.createTempFile(Path.of("."), "last-check-", ".tmp");
        try {
            Files.writeString(temp, now.toString(), StandardCharsets.UTF_8);
            Files.move(temp, CHECK_FILE, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static LocalDateTime readLastCheck() {
        try {
            if (Files.exists(CHECK_FILE)) {
                String saved = Files.readString(CHECK_FILE, StandardCharsets.UTF_8).trim();
                if (!saved.isEmpty()) return LocalDateTime.parse(saved);
            }
        } catch (IOException | DateTimeParseException e) {
            System.err.println("Не удалось прочитать время последней проверки: " + e.getMessage());
        }
        return LocalDateTime.now();
    }

    private void notifyUser(String title, String message) {
        System.out.println("\n" + title + ": " + message);
        if (trayIcon != null) trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO);
    }

    public void startTray() throws AWTException {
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
}
