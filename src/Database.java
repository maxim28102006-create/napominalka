import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;

public final class Database {
    private final Properties config = new Properties();

    static final boolean LOCAL = Boolean.getBoolean("napominalka.sqlite");
    static final Path DATA = LOCAL ? Path.of(System.getenv("LOCALAPPDATA"), "Napominalka", "data") : Path.of(".");

    public Database() throws IOException, SQLException {
        if (LOCAL) {
            Files.createDirectories(DATA);
            config.setProperty("foreign_keys", "true");
            config.setProperty("busy_timeout", "5000");
            try (Connection db = connect(); Statement st = db.createStatement()) {
                db.setAutoCommit(false);
                for (String sql : SCHEMA) st.execute(sql);
                db.commit();
            }
            return;
        }
        try (var input = Files.newInputStream(Path.of("db.properties"))) {
            config.load(input);
        }
    }

    Connection connect() throws SQLException {
        if (LOCAL) return DriverManager.getConnection("jdbc:sqlite:" + DATA.resolve("tasks.db"), config);
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/napominalka", config);
    }
    // SQLite triggers keep dependent rows in sync within the same statement.
    private static final String[] SCHEMA = {
        "CREATE TABLE IF NOT EXISTS users(user_id INTEGER PRIMARY KEY,username TEXT UNIQUE NOT NULL,imported INTEGER DEFAULT 1)",
        "CREATE TABLE IF NOT EXISTS tasks(task_id INTEGER PRIMARY KEY AUTOINCREMENT,user_id INTEGER NOT NULL REFERENCES users,"
            + "note TEXT NOT NULL,schedule TEXT NOT NULL,completed INTEGER NOT NULL,last_reminder TEXT)",
        "CREATE TABLE IF NOT EXISTS task_completions(task_id INTEGER REFERENCES tasks ON DELETE CASCADE,"
            + "occurrence_date TEXT,PRIMARY KEY(task_id,occurrence_date))",
        "CREATE TABLE IF NOT EXISTS undated_reminders(task_id INTEGER REFERENCES tasks ON DELETE CASCADE,"
            + "sent_on TEXT,PRIMARY KEY(task_id,sent_on))",
        "CREATE TABLE IF NOT EXISTS task_edits(task_id INTEGER REFERENCES tasks ON DELETE CASCADE,"
            + "original_day TEXT,event_time TEXT NOT NULL,title TEXT NOT NULL,cancelled INTEGER DEFAULT 0,PRIMARY KEY(task_id,original_day))",
        "CREATE TRIGGER IF NOT EXISTS reset_edits AFTER UPDATE OF note,schedule ON tasks BEGIN "
            + "DELETE FROM task_edits WHERE task_id=NEW.task_id AND NOT cancelled; END",
        "CREATE TRIGGER IF NOT EXISTS record_reminder AFTER UPDATE OF last_reminder ON tasks BEGIN "
            + "INSERT INTO undated_reminders VALUES(NEW.task_id,NEW.last_reminder); END",
        "CREATE TRIGGER IF NOT EXISTS clear_completion AFTER INSERT ON task_edits WHEN NEW.cancelled BEGIN "
            + "DELETE FROM task_completions WHERE task_id=NEW.task_id AND occurrence_date=NEW.original_day; END",
        "CREATE TRIGGER IF NOT EXISTS clear_edited_completion AFTER UPDATE OF cancelled ON task_edits WHEN NEW.cancelled BEGIN "
            + "DELETE FROM task_completions WHERE task_id=NEW.task_id AND occurrence_date=NEW.original_day; END"
    };
}
