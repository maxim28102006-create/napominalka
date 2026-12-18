import java.io.IOException;
import java.sql.SQLException;
import java.awt.AWTException;
import java.awt.SystemTray;

public final class Main {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--gui")) {
            javafx.application.Application.launch(Planner.class, args);
            return;
        }
        TaskService service;
        try {
            Database database = new Database();
            service = new TaskService(new TaskRepository(database, System.getProperty("user.name")));
        } catch (IOException | SQLException | IllegalArgumentException e) {
            System.err.println("Не удалось прочитать задачи: " + e.getMessage());
            return;
        }

        ReminderService reminders = new ReminderService(service);
        boolean background = args.length > 0 && args[0].equals("--background");
        if (background) {
            if (!SystemTray.isSupported()) {
                System.err.println("Системные уведомления недоступны.");
                return;
            }
            try {
                reminders.startTray();
            } catch (AWTException e) {
                System.err.println("Не удалось запустить значок уведомлений: " + e.getMessage());
                return;
            }
            reminders.watchReminders();
            return;
        }
        Thread thread = new Thread(reminders::watchReminders, "reminders");
        thread.setDaemon(true);
        thread.start();
        new TaskController(service).run();
    }
}
