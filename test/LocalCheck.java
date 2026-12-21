import java.time.*;
public class LocalCheck {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        if (!Database.LOCAL || java.nio.file.Files.exists(Database.DATA.resolve("tasks.db")))
            throw new IllegalStateException("Use a fresh test directory");
        var db = new Database();
        var repo = new TaskRepository(db, System.getProperty("user.name"));
        var d = LocalDate.now();
        repo.add("Задача", "A:" + d + ":09:30");
        var t = repo.findAll().get(0);
        repo.setCompletion(t.id(), d, true);
        repo.editOne(t, new Task.Event(d, d.atTime(10,30), "Утро"));
        t = repo.findAll().get(0);
        check(t.dates().contains(d) && t.event(d).title().equals("Утро"));
        repo.deleteOne(t, d);
        repo.edit(t, "Серия", "W:" + d + ":10:30");
        t = repo.findAll().get(0);
        check(t.dates().isEmpty() && !t.occursOn(d) && t.occursOn(d.plusWeeks(1)));
        repo.delete(t.id());
        repo.add("Без даты", "");
        t = repo.findAll().get(0);
        check(repo.claimReminder(t.id(),d) && !repo.claimReminder(t.id(),d));
        check(repo.findAll().get(0).reminderDates().contains(d));
        repo.delete(t.id());
        var time = LocalDateTime.now().plusMinutes(25).withSecond(0).withNano(0);
        repo.add("Проверка установки", "D:" + time.toLocalDate() + ":" + time.toLocalTime());
        System.out.println("SQLite OK " + time);
    }
}
