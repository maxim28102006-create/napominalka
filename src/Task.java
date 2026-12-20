import java.time.*;
import java.util.Set;

public record Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates,
                   Set<LocalDate> reminderDates) {
    public Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates) {
        this(id, title, done, schedule, dates, new java.util.HashSet<>());
    }

    boolean recurring() {
        return isRecurring(schedule);
    }

    static boolean isRecurring(String schedule) {
        return schedule.startsWith("W:") || schedule.startsWith("M:") || schedule.startsWith("A:");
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
        if (parts[0].equals("A")) {
            LocalDate start = LocalDate.parse(parts[1]);
            LocalDateTime candidate = now.toLocalDate().atTime(time);
            if (candidate.toLocalDate().isBefore(start)) return start.atTime(time);
            return candidate.isAfter(now) ? candidate : candidate.plusDays(1);
        }
        LocalDate day = now.toLocalDate();
        if (!day.atTime(time).isAfter(now)) day = day.plusDays(1);
        LocalDate start = parts[1].contains("-") ? LocalDate.parse(parts[1]) : null;
        if (start != null && start.isAfter(day)) day = start;
        if (parts[0].equals("W")) {
            DayOfWeek weekday = start == null ? DayOfWeek.of(Integer.parseInt(parts[1])) : start.getDayOfWeek();
            return day.with(java.time.temporal.TemporalAdjusters.nextOrSame(weekday)).atTime(time);
        }
        int number = start == null ? Integer.parseInt(parts[1]) : start.getDayOfMonth();
        if (number < 1 || number > 31) throw new IllegalArgumentException("Некорректное число месяца");
        YearMonth month = YearMonth.from(day);
        if (number < day.getDayOfMonth()) month = month.plusMonths(1);
        while (month.lengthOfMonth() < number) month = month.plusMonths(1);
        return month.atDay(number).atTime(time);
    }

    boolean occursOn(LocalDate date) {
        if (schedule.isEmpty()) return reminderDates.contains(date);
        return nextEvent(schedule, date.atStartOfDay().minusNanos(1)).toLocalDate().equals(date);
    }
}
