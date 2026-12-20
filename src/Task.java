import java.time.*;
import java.util.*;

public record Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates,
                   Set<LocalDate> reminderDates, Map<LocalDate, Event> edits) {
    public Task(long id, String title, boolean done, String schedule, Set<LocalDate> dates) {
        this(id, title, done, schedule, dates, new HashSet<>(), new HashMap<>());
    }

    boolean recurring() {
        return isRecurring(schedule);
    }

    static boolean isRecurring(String schedule) {
        return schedule.startsWith("W:") || schedule.startsWith("M:") || schedule.startsWith("A:");
    }

    record Event(LocalDate original, LocalDateTime time, String title, boolean cancelled) {
        Event(LocalDate original, LocalDateTime time, String title) {
            this(original, time, title, false);
        }
    }

    Event event(LocalDate original) {
        Event edit = edits.get(original);
        if (edit != null) return edit;
        return new Event(original, nextEvent(schedule, original.atStartOfDay().minusNanos(1)), title);
    }

    List<Event> events(LocalDate from, LocalDate through) {
        List<Event> result = new ArrayList<>();
        if (schedule.isEmpty()) return result;
        LocalDateTime next = nextEvent(schedule, from.atStartOfDay().minusNanos(1));
        while (!next.toLocalDate().isAfter(through)) {
            LocalDate day = next.toLocalDate();
            if (!day.isBefore(from) && !edits.containsKey(day))
                result.add(new Event(day, next, title));
            if (!recurring()) break;
            next = nextEvent(schedule, next);
        }
        for (Event edit : edits.values()) {
            if (edit.cancelled()) continue;
            LocalDate day = edit.time().toLocalDate();
            if (!day.isBefore(from) && !day.isAfter(through)) result.add(edit);
        }
        result.sort(Comparator.comparing(Event::time).thenComparing(Event::original));
        return result;
    }

    LocalDate occurrence() {
        LocalDate today = LocalDate.now();
        LocalDateTime next = nextEvent(schedule, today.atStartOfDay().minusNanos(1));
        while (edits.containsKey(next.toLocalDate())) next = nextEvent(schedule, next);
        return events(today, next.toLocalDate()).get(0).original();
    }

    List<LocalDate> keysOn(LocalDate day) {
        if (schedule.isEmpty()) return reminderDates.contains(day) ? List.of(day) : List.of();
        return events(day, day).stream().map(Event::original).toList();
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
        return !keysOn(date).isEmpty();
    }
}
