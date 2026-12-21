import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.time.*;
import java.util.HashSet;

public final class TaskRepository {
    private static final Path DATA_FILE = Path.of("tasks.txt");
    private final Database database;
    private final User user;

    public TaskRepository(Database database, String name) throws IOException, SQLException {
        this.database = database;
        try (Connection db = database.connect()) {
            db.setAutoCommit(false);

            try (var create = db.prepareStatement("INSERT INTO users(username) VALUES (?) ON CONFLICT DO NOTHING")) {
                create.setString(1, name);
                create.executeUpdate();
            }
            boolean imported;
            try (var find = db.prepareStatement("SELECT user_id, imported FROM users WHERE username=?" + (Database.LOCAL ? "" : " FOR UPDATE"))) {
                find.setString(1, name);
                try (var rows = find.executeQuery()) {
                    rows.next();
                    user = new User(rows.getLong(1), name);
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
                    mark.setLong(1, user.id());
                    mark.executeUpdate();
                }
            }
            db.commit();
        }
    }

    private void insert(Connection db, String title, String schedule, boolean done) throws SQLException {
        Task task = new Task(0, title, done, schedule, new HashSet<>());
        if (!schedule.isEmpty()) Task.nextEvent(schedule, LocalDateTime.now());
        String sql = "INSERT INTO tasks(user_id,note,schedule,completed) VALUES (?,?,?,?) RETURNING task_id";
        try (var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, user.id());
            stmt.setString(2, title);
            stmt.setString(3, schedule);
            stmt.setBoolean(4, done && !task.recurring());
            try (var rows = stmt.executeQuery()) {
                rows.next();
                if (done && task.recurring()) writeOccurrence(db, rows.getLong(1), task.occurrence(), true);
            }
        }
    }

    private void execute(String sql, long id) throws SQLException {
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, id);
            stmt.setLong(2, user.id());
            stmt.executeUpdate();
        }
    }

    private void writeOccurrence(Connection db, long id, LocalDate date, boolean checked) throws SQLException {
        String sql = checked
                ? "INSERT INTO task_completions(occurrence_date,task_id) SELECT ?,task_id FROM tasks WHERE task_id=? AND user_id=? ON CONFLICT DO NOTHING"
                : "DELETE FROM task_completions WHERE occurrence_date=? AND task_id IN (SELECT task_id FROM tasks WHERE task_id=? AND user_id=?)";
        try (var stmt = db.prepareStatement(sql)) {
            stmt.setObject(1, date);
            stmt.setLong(2, id);
            stmt.setLong(3, user.id());
            stmt.executeUpdate();
        }
    }

    private static LocalDate date(ResultSet rows, int index) throws SQLException {
        String value = rows.getString(index);
        return value == null ? null : LocalDate.parse(value);
    }

    public List<Task> findAll() throws SQLException {
        List<Task> loaded = new ArrayList<>();
        String sql = "SELECT t.task_id,note,completed,schedule,occurrence_date,sent_on FROM tasks t "
                + "LEFT JOIN task_completions USING(task_id) LEFT JOIN undated_reminders USING(task_id) WHERE user_id=? ORDER BY t.task_id";
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setLong(1, user.id());
            try (var rows = stmt.executeQuery()) {
                Task current = null;
                while (rows.next()) {
                    long id = rows.getLong(1);
                    if (current == null || current.id() != id) {
                        current = new Task(id, rows.getString(2), rows.getBoolean(3), rows.getString(4), new HashSet<>());
                        loaded.add(current);
                    }
                    LocalDate date = date(rows, 5);
                    if (date != null) current.dates().add(date);
                    LocalDate sent = date(rows, 6);
                    if (sent != null) current.reminderDates().add(sent);
                }
            }
            var byId = new java.util.HashMap<Long, Task>();
            for (Task task : loaded) byId.put(task.id(), task);
            try (var query = db.prepareStatement("SELECT task_id, original_day, event_time, title, cancelled "
                    + "FROM task_edits JOIN tasks USING(task_id) WHERE user_id=?")) {
                query.setLong(1, user.id());
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        Task task = byId.get(rows.getLong(1));
                        LocalDate day = date(rows, 2);
                        if (task != null && task.recurring())
                            task.edits().put(day, new Task.Event(day, Database.LOCAL ? LocalDateTime.parse(rows.getString(3)) : rows.getObject(3, LocalDateTime.class), rows.getString(4), rows.getBoolean(5)));
                    }
                }
            }
        }
        return loaded;
    }


    public void add(String title, String schedule) throws SQLException {
        try (Connection db = database.connect()) {
            insert(db, title, schedule, false);
        }
    }

    public void editOne(Task task, Task.Event event) throws SQLException {
        String sql = "INSERT INTO task_edits(task_id,original_day,event_time,title) "
                + "SELECT task_id,?,?,? FROM tasks WHERE task_id=? AND user_id=? AND note=? AND schedule=? "
                + "ON CONFLICT(task_id,original_day) DO UPDATE SET event_time=excluded.event_time,title=excluded.title WHERE NOT task_edits.cancelled";
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setObject(1, event.original());
            stmt.setObject(2, event.time());
            stmt.setString(3, event.title());
            stmt.setLong(4, task.id());
            stmt.setLong(5, user.id());
            stmt.setString(6, task.title());
            stmt.setString(7, task.schedule());
            if (stmt.executeUpdate() != 1) throw new SQLException("Обновите список задач.");
        }
    }

    public void edit(Task original, String title, String schedule) throws SQLException {
        String sql = Database.LOCAL
                ? "UPDATE tasks SET note=?,schedule=?,completed=CASE WHEN ? THEN false ELSE completed END "
                    + "WHERE task_id=? AND user_id=? AND note=? AND schedule=? RETURNING task_id"
                : "WITH changed AS (UPDATE tasks SET note=?, schedule=?, "
                + "completed=CASE WHEN ? THEN false ELSE completed END "
                + "WHERE task_id=? AND user_id=? AND note=? AND schedule=? RETURNING task_id), "
                + "cleared AS (DELETE FROM task_edits WHERE NOT cancelled AND task_id IN (SELECT task_id FROM changed)) "
                + "SELECT task_id FROM changed";
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setString(1, title);
            stmt.setString(2, schedule);
            stmt.setBoolean(3, Task.isRecurring(schedule));
            stmt.setLong(4, original.id());
            stmt.setLong(5, user.id());
            stmt.setString(6, original.title());
            stmt.setString(7, original.schedule());
            if (!stmt.executeQuery().next()) {
                throw new SQLException("Задача уже изменена или удалена. Обновите список.");
            }
        }
    }

    public void toggle(long id) throws SQLException {
        execute("UPDATE tasks SET completed = NOT completed WHERE task_id=? AND user_id=?", id);
    }

    public boolean claimReminder(long id, LocalDate today) throws SQLException {
        String sql = Database.LOCAL
                ? "UPDATE tasks SET last_reminder=? WHERE task_id=? AND user_id=? "
                    + "AND NOT completed AND schedule='' AND (last_reminder IS NULL OR last_reminder<=?)"
                : "WITH claimed AS (UPDATE tasks SET last_reminder=? WHERE task_id=? AND user_id=? "
                + "AND NOT completed AND schedule='' AND (last_reminder IS NULL OR last_reminder<=?) "
                + "RETURNING task_id, last_reminder) INSERT INTO undated_reminders(task_id, sent_on) "
                + "SELECT task_id, last_reminder FROM claimed ON CONFLICT DO NOTHING";
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setObject(1, today);
            stmt.setLong(2, id);
            stmt.setLong(3, user.id());
            stmt.setObject(4, today.minusDays(9));
            return stmt.executeUpdate() == 1;
        }
    }

    public void deleteOne(Task task, LocalDate day) throws SQLException {
        Task.Event item = task.event(day);
        String sql = Database.LOCAL
                ? "INSERT INTO task_edits(task_id,original_day,event_time,title,cancelled) "
                    + "SELECT task_id,?,?,?,true FROM tasks WHERE task_id=? AND user_id=? AND note=? AND schedule=? "
                    + "ON CONFLICT(task_id,original_day) DO UPDATE SET cancelled=true RETURNING task_id"
                : "WITH skipped AS (INSERT INTO task_edits(task_id,original_day,event_time,title,cancelled) "
                + "SELECT task_id,?,?,?,true FROM tasks WHERE task_id=? AND user_id=? AND note=? AND schedule=? "
                + "ON CONFLICT(task_id,original_day) DO UPDATE SET cancelled=true RETURNING task_id,original_day), "
                + "cleared AS (DELETE FROM task_completions c USING skipped s "
                + "WHERE c.task_id=s.task_id AND c.occurrence_date=s.original_day) SELECT task_id FROM skipped";
        try (Connection db = database.connect(); var stmt = db.prepareStatement(sql)) {
            stmt.setObject(1, day);
            stmt.setObject(2, item.time());
            stmt.setString(3, item.title());
            stmt.setLong(4, task.id());
            stmt.setLong(5, user.id());
            stmt.setString(6, task.title());
            stmt.setString(7, task.schedule());
            if (!stmt.executeQuery().next()) throw new SQLException("Обновите список задач.");
        }
    }

    public void delete(long id) throws SQLException {
        execute("DELETE FROM tasks WHERE task_id=? AND user_id=?", id);
    }

    public void setCompletion(long id, LocalDate date, boolean completed) throws SQLException {
        try (Connection db = database.connect()) {
            writeOccurrence(db, id, date, completed);
        }
    }
}
