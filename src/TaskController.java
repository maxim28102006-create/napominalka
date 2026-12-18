import java.util.List;
import java.util.Scanner;
import java.time.*;
import java.time.format.*;
import java.sql.SQLException;

public final class TaskController {
    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    public void run() {
        Scanner scanner = System.console() == null
                ? new Scanner(System.in, java.nio.charset.StandardCharsets.UTF_8)
                : new Scanner(System.console().reader());
        while (true) {
            System.out.println("\n1. Показать задачи  2. Добавить  3. Изменить статус  4. Удалить  0. Выход");
            if (!scanner.hasNextLine()) return;
            String choice = scanner.nextLine().trim();
            if (choice.equals("0")) return;
            try {
                switch (choice) {
                    case "1" -> show(service.list());
                    case "2" -> add(scanner);
                    case "3" -> select(scanner, false);
                    case "4" -> select(scanner, true);
                    default -> System.out.println("Выберите пункт меню от 0 до 4.");
                }
            } catch (SQLException e) {
                System.err.println("Не удалось сохранить изменения: " + e.getMessage());
            }
        }
    }

    private void show(List<Task> tasks) {
        if (tasks.isEmpty()) System.out.println("Задач пока нет.");
        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            System.out.printf("%d. [%s] %s %s%n", i + 1, task.checked() ? "x" : " ", task.title(), task.schedule() + task.dateLabel());
        }
    }

    private void add(Scanner scanner) throws SQLException {
        System.out.print("Название задачи: ");
        String title = scanner.nextLine().trim();
        if (title.isEmpty() || title.contains("\t") || title.contains("\n")) {
            System.out.println("Введите непустое название без табуляции.");
            return;
        }
        System.out.print("Расписание: 1 — без даты, 2 — дата, 3 — день недели, 4 — число месяца, 5 — ежедневно: ");
        String kind = scanner.nextLine().trim();
        String schedule;
        try {
            schedule = switch (kind) {
                case "1" -> "";
                case "5" -> "A:" + LocalDate.now();
                case "2" -> {
                    System.out.print("Дата (ГГГГ-ММ-ДД): ");
                    yield "D:" + LocalDate.parse(scanner.nextLine().trim());
                }
                case "3" -> {
                    System.out.print("День недели (1=понедельник, 7=воскресенье): ");
                    DayOfWeek weekday = DayOfWeek.of(Integer.parseInt(scanner.nextLine().trim()));
                    yield "W:" + LocalDate.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(weekday));
                }
                case "4" -> {
                    System.out.print("Число месяца (1–31): ");
                    int day = Integer.parseInt(scanner.nextLine().trim());
                    if (day < 1 || day > 31) throw new IllegalArgumentException();
                    yield "M:" + Task.nextEvent("M:" + day + ":00:00",
                            LocalDate.now().atStartOfDay().minusNanos(1)).toLocalDate();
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
        service.add(title, schedule);
    }

    private void select(Scanner scanner, boolean delete) throws SQLException {
        List<Task> tasks = service.list();
        int index = readIndex(scanner, tasks);
        if (index < 0) return;
        if (delete) service.delete(tasks.get(index));
        else service.toggle(tasks.get(index));
    }

    private int readIndex(Scanner scanner, List<Task> tasks) {
        show(tasks);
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
}
