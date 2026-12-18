import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Properties;

public final class Database {
    private final Properties config = new Properties();

    public Database() throws IOException {
        try (var input = Files.newInputStream(Path.of("db.properties"))) {
            config.load(input);
        }
    }

    Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/napominalka", config);
    }
}
