import java.time.*;
import java.util.Set;

public record Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates) {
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

    static LocalDateTime nextEvent(String schedule, LocalDateTime now) {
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
}
