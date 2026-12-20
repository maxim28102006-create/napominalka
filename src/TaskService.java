import java.sql.SQLException;
import java.util.List;
import java.time.LocalDate;

public final class TaskService {
    private final TaskRepository repository;

    public TaskService(TaskRepository repository) {
        this.repository = repository;
    }

    public List<Task> list() throws SQLException {
        return repository.findAll();
    }

    public void add(String title, String schedule) throws SQLException {
        repository.add(title, schedule);
    }

    public void editOne(Task task, Task.Event event) throws SQLException {
        if (!task.recurring()) throw new IllegalArgumentException();
        repository.editOne(task, event);
    }

    public void edit(Task original, String title, String schedule) throws SQLException {
        repository.edit(original, title, schedule);
    }

    public void toggle(Task task) throws SQLException {
        toggle(task, task.recurring() ? task.occurrence() : null);
    }

    public void toggle(Task task, LocalDate date) throws SQLException {
        if (task.recurring()) {
            repository.setCompletion(task.id(), date, !task.dates().contains(date));
        } else {
            repository.toggle(task.id());
        }
    }

    public void deleteOne(Task task, LocalDate day) throws SQLException {
        if (!task.recurring()) throw new IllegalArgumentException();
        repository.deleteOne(task, day);
    }

    public void delete(Task task) throws SQLException {
        repository.delete(task.id());
    }

    public boolean claimReminder(Task task, LocalDate date) throws SQLException {
        return repository.claimReminder(task.id(), date);
    }
}
