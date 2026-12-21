import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.util.prefs.Preferences;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

public class Planner extends Application {
    private final Preferences settings = Preferences.userRoot().node("ru/mirea/napominalka");
    private final String baseCss = Database.LOCAL ? Planner.class.getResource("/planner.css").toExternalForm() : Path.of("planner.css").toUri().toString();
    private final String darkCss = Database.LOCAL ? Planner.class.getResource("/dark.css").toExternalForm() : Path.of("dark.css").toUri().toString();
    private final ToggleButton theme = new ToggleButton();

    private void applyTheme(Scene scene) {
        boolean dark = theme.isSelected();
        if (dark) scene.getStylesheets().setAll(baseCss, darkCss);
        else scene.getStylesheets().setAll(baseCss);
        String action = dark ? "Включить светлую тему" : "Включить тёмную тему";
        theme.setText(dark ? "☀" : "☾");
        theme.setAccessibleText(action);
        theme.setTooltip(new Tooltip(action));
    }

    private void styleDialog(DialogPane pane) {
        pane.getStylesheets().setAll(baseCss);
        if (theme.isSelected()) pane.getStylesheets().add(darkCss);
    }
    private final Locale ru = Locale.forLanguageTag("ru");
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", ru);
    private final VBox rows = new VBox(10);
    private final VBox sidebar = new VBox(6);
    private final Label heading = label("", "heading");
    private final Label status = label("", "summary");
    private final ProgressBar progress = new ProgressBar(0);
    private final GridPane calendar = new GridPane();
    private final Label monthName = label("", "month");
    private final TextField search = new TextField();
    private final String[] filters = {"Все задачи", "Сегодня", "Без даты", "Выполненные"};
    private final Button[] navigation = new Button[filters.length];
    private final java.util.concurrent.ExecutorService worker =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "planner-db"));
    private YearMonth month = YearMonth.now();
    private LocalDate selected;
    private int filter;
    private List<Task> tasks = List.of();
    private final java.util.Set<Long> pending = new java.util.HashSet<>();
    private TaskService service;
    private Stage window;
    private BorderPane root;

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static Button button(String title, String style, Runnable action) {
        Button button = new Button(title);
        button.getStyleClass().add(style);
        button.setOnAction(e -> action.run());
        return button;
    }

    private static HBox line(double gap, javafx.scene.Node... children) {
        HBox box = new HBox(gap, children);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Region spacer() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    @Override public void start(Stage stage) {
        window = stage;
        try {
            service = new TaskService(new TaskRepository(new Database(), System.getProperty("user.name")));
        } catch (Exception e) {
            error(e);
            Platform.exit();
            return;
        }
        sidebar.getStyleClass().add("sidebar");
        theme.getStyleClass().add("theme");
        theme.setSelected(settings.getBoolean("dark", true));
        sidebar.getChildren().add(line(6, label("✓", "logo"), label("Напоминалка", "brand"), spacer(), theme));
        sidebar.getChildren().add(new Region());
        String[] icons = {"\uE8FD", "\uE787", "\uE8B7", "\uE930"};
        for (int i = 0; i < filters.length; i++) {
            int index = i;
            navigation[i] = button(filters[i], "nav", () -> {
                filter = index;
                selected = index == 1 ? LocalDate.now() : null;
                if (selected != null) month = YearMonth.from(selected);
                render();
            });
            navigation[i].setGraphic(label(icons[i], "glyph"));
            navigation[i].setMaxWidth(Double.MAX_VALUE);
            sidebar.getChildren().add(navigation[i]);
        }
        sidebar.setPrefWidth(272);
        VBox calendarPanel = new VBox(6, line(3, monthName, spacer(),
                button("‹", "arrow", () -> shift(-1)), button("›", "arrow", () -> shift(1))), calendar);
        ToggleButton calendarButton = new ToggleButton("Календарь");
        calendarButton.getStyleClass().add("nav");
        calendarButton.setGraphic(label("\uE8D1", "glyph"));
        calendarButton.setMaxWidth(Double.MAX_VALUE);
        calendarPanel.visibleProperty().bind(calendarButton.selectedProperty());
        calendarPanel.managedProperty().bind(calendarButton.selectedProperty());
        sidebar.getChildren().addAll(calendarButton, calendarPanel);
        search.setPromptText("Поиск по названию");
        search.textProperty().addListener((o, before, after) -> render());
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        Button add = button("Новая задача", "primary", () -> taskForm(null, null));
        add.setGraphic(label("\uE710", "glyph"));
        progress.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progress, Priority.ALWAYS);
        VBox header = new VBox(15, line(10, heading, spacer(), add), line(18, status, progress));
        header.getStyleClass().add("hero");
        HBox.setHgrow(search, Priority.ALWAYS);
        HBox field = line(8, label("\uE721", "glyph"), search);
        field.getStyleClass().add("search");
        HBox.setHgrow(field, Priority.ALWAYS);
        Button refresh = button("Обновить", "soft", () -> update(() -> {}));
        refresh.setGraphic(label("\uE72C", "glyph"));
        VBox main = new VBox(18, header, line(12, field, refresh), scroll);
        main.getStyleClass().add("main");
        root = new BorderPane(main);
        root.setLeft(sidebar);
        Scene scene = new Scene(root, 1020, 680);
        applyTheme(scene);
        theme.setOnAction(e -> {
            applyTheme(scene);
            settings.putBoolean("dark", theme.isSelected());
        });
        stage.setScene(scene);
        stage.setTitle("Напоминалка");
        stage.setMinWidth(910);
        stage.setMinHeight(610);
        stage.show();
        update(() -> {});
        ReminderService reminders = new ReminderService(service);
        reminders.onUndatedReminder((id, date) -> Platform.runLater(() -> update(() -> {})));
        try {
            if (java.awt.SystemTray.isSupported()) reminders.startTray();
        } catch (java.awt.AWTException e) {
            error(e);
        }
        Thread thread = new Thread(reminders::watchReminders, "reminders");
        thread.setDaemon(true);
        thread.start();
    }

    @Override public void stop() {
        worker.shutdown();
        if (java.awt.SystemTray.isSupported()) {
            var tray = java.awt.SystemTray.getSystemTray();
            for (var icon : tray.getTrayIcons()) tray.remove(icon);
        }
    }

    private void shift(int amount) {
        month = month.plusMonths(amount);
        drawCalendar();
    }

    private void drawCalendar() {
        String title = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", ru));
        monthName.setText(Character.toUpperCase(title.charAt(0)) + title.substring(1));
        calendar.getChildren().clear();
        String[] names = {"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};
        for (int i = 0; i < 7; i++) calendar.add(label(names[i], "weekday"), i, 0);
        int cell = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int i = 1; i <= month.lengthOfMonth(); i++, cell++) {
            LocalDate date = month.atDay(i);
            Button day = button(String.valueOf(i), "day", () -> {
                filter = -1;
                selected = date;
                render();
            });
            if (date.equals(LocalDate.now())) day.getStyleClass().add("today");
            List<String> colors = tasks.stream().flatMap(t -> t.keysOn(date).stream()
                    .map(key -> t.schedule().isEmpty() ? "undated" : marker(t, t.recurring() ? t.dates().contains(key) : t.done())))
                    .distinct().sorted().toList();
            if (!colors.isEmpty()) {
                day.getStyleClass().add("scheduled");
                day.setGraphic(dayCircle(i, colors));
                day.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                day.setAccessibleText(date.format(dateFormat));
            }
            if (date.equals(selected)) day.getStyleClass().add("active");
            calendar.add(day, cell % 7, cell / 7 + 1);
        }
    }

    static StackPane dayCircle(int number, List<String> colors) {
        StackPane circle = new StackPane();
        circle.setMinSize(28, 28);
        circle.setPrefSize(28, 28);
        circle.setMaxSize(28, 28);
        circle.setSnapToPixel(false);
        double angle = 360.0 / colors.size();
        for (int i = 0; i < colors.size(); i++) {
            var sector = new javafx.scene.shape.Arc(14, 14, 14, 14, 90 + i * angle, angle);
            sector.setType(javafx.scene.shape.ArcType.ROUND);
            sector.setManaged(false);
            sector.getStyleClass().add(colors.get(i));
            circle.getChildren().add(sector);
        }
        var digits = new javafx.scene.text.Text(String.valueOf(number));
        digits.setBoundsType(javafx.scene.text.TextBoundsType.VISUAL);
        digits.getStyleClass().add("day-number");
        circle.getChildren().add(digits);
        circle.setMouseTransparent(true);
        return circle;
    }

    private String marker(Task task, boolean checked) {
        if (checked) return "completed";
        if (task.schedule().isEmpty()) return "undated";
        return switch (task.schedule().charAt(0)) {
            case 'A' -> "daily";
            case 'W' -> "weekly";
            case 'M' -> "monthly";
            default -> "once";
        };
    }

    private void render() {
        heading.setText(filter < 0 ? selected.format(dateFormat) : filters[filter]);
        for (int i = 0; i < navigation.length; i++) {
            navigation[i].getStyleClass().remove("active");
            if (filter == i) navigation[i].getStyleClass().add("active");
        }
        drawCalendar();
        rows.getChildren().clear();
        int done = 0;
        for (Task task : tasks) {
            if (filter == 2 && !task.schedule().isEmpty()) continue;
            List<LocalDate> keys = selected != null ? task.keysOn(selected)
                    : List.of(task.recurring() ? task.occurrence() : LocalDate.now());
            for (LocalDate date : keys) {
                String title = task.recurring() ? task.event(date).title() : task.title();
                if (!title.toLowerCase(ru).contains(search.getText().strip().toLowerCase(ru))) continue;
                boolean checked = task.recurring() ? task.dates().contains(date) : task.done();
                if (filter == 3 && !checked) continue;
                if (checked) done++;
                rows.getChildren().add(card(task, date, checked, title));
            }
        }
        int count = rows.getChildren().size();
        status.setText("Выполнено " + done + " из " + count);
        progress.setProgress(count == 0 ? 0 : (double) done / count);
        if (count == 0) rows.getChildren().add(label("Здесь пока нет задач", "empty"));
    }

    private HBox card(Task task, LocalDate date, boolean checked, String displayTitle) {
        CheckBox box = new CheckBox();
        box.setSelected(checked);
        box.setAccessibleText(displayTitle);
        box.setDisable(pending.contains(task.id()));
        box.setOnAction(e -> {
            pending.add(task.id());
            box.setDisable(true);
            update(() -> service.toggle(task, date), () -> pending.remove(task.id()));
        });
        String info = "2–3 напоминания в месяц";
        String type = "Без даты";
        if (!task.schedule().isEmpty()) {
            String[] parts = task.schedule().split(":", 3);
            type = switch (parts[0]) {
                case "A" -> "Ежедневно";
                case "W" -> "Еженедельно";
                case "M" -> "Ежемесячно";
                default -> "Разовая";
            };
            LocalDate event = task.recurring() ? task.event(date).time().toLocalDate() : LocalDate.parse(parts[1]);
            if (task.recurring()) parts[2] = task.event(date).time().toLocalTime().toString();
            info = event.format(dateFormat) + "   ·   " + parts[2];
        }
        Label badge = label(checked ? "Готово" : type, "badge");
        badge.getStyleClass().add(marker(task, checked));
        badge.setMinWidth(Region.USE_PREF_SIZE);
        Label title = label(displayTitle, checked ? "done" : "task");
        title.setWrapText(true);
        VBox details = new VBox(5, title, line(7, label("◷", "clock"), label(info, "muted")));
        details.setMinWidth(0);
        HBox.setHgrow(details, Priority.ALWAYS);
        Button remove = button("\uE74D", "remove", () -> {
            ButtonType delete = new ButtonType("Удалить", ButtonBar.ButtonData.OK_DONE);
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, displayTitle, delete, ButtonType.CANCEL);
            confirm.initOwner(window);
            DialogPane pane = confirm.getDialogPane();
            styleDialog(pane);
            confirm.setTitle("Удаление задачи");
            confirm.setHeaderText("Удалить задачу?");
            ((Button) pane.lookupButton(ButtonType.CANCEL)).setText("Отмена");
            CheckBox series = new CheckBox();
            if (task.recurring()) {
                Task.Event item = task.event(date);
                String single = "Только " + item.time().toLocalDate().format(dateFormat) + " в " + item.time().toLocalTime();
                Label scope = label(single, "muted");
                scope.setWrapText(true);
                series.setGraphic(label("Удалить всю серию", "task"));
                series.setAccessibleText("Удалить всю серию");
                Button action = (Button) pane.lookupButton(delete);
                action.setText("Удалить повтор");
                series.setOnAction(event -> {
                    boolean all = series.isSelected();
                    confirm.setHeaderText(all ? "Удалить всю серию?" : "Удалить один повтор?");
                    scope.setText(all ? "Удалятся все повторы и история выполнения." : single);
                    action.setText(all ? "Удалить серию" : "Удалить повтор");
                });
                confirm.setHeaderText("Удалить один повтор?");
                Label name = label(displayTitle, "task");
                name.setWrapText(true);
                pane.setContent(new VBox(12, name, scope, series));
            }
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != delete) return;
            if (task.recurring() && !series.isSelected()) update(() -> service.deleteOne(task, date));
            else update(() -> service.delete(task));
        });
        remove.setAccessibleText("Удалить " + displayTitle);
        remove.setTooltip(new Tooltip("Удалить задачу"));
        Region stripe = new Region();
        stripe.getStyleClass().addAll("stripe", marker(task, checked));
        Button edit = button("\uE70F", "edit", () -> taskForm(task, date));
        edit.setAccessibleText("Редактировать " + displayTitle);
        edit.setTooltip(new Tooltip("Редактировать задачу"));
        HBox card = line(12, stripe, box, details, badge, line(2, edit, remove));
        card.getStyleClass().add("card");
        return card;
    }

    private void taskForm(Task original, LocalDate key) {
        boolean editing = original != null;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window);
        dialog.setTitle(editing ? "Редактирование задачи" : "Новая задача");
        DialogPane pane = dialog.getDialogPane();
        styleDialog(pane);
        TextField name = new TextField(editing ? original.title() : "");
        name.setPromptText("Например, йога");
        ComboBox<String> repeat = new ComboBox<>();
        repeat.getItems().addAll("Без даты", "Один раз", "Каждую неделю", "Каждый месяц", "Ежедневно");
        repeat.setMaxWidth(Double.MAX_VALUE);
        DatePicker date = new DatePicker(selected == null ? LocalDate.now() : selected);
        date.setEditable(false);
        TextField time = new TextField("16:00");
        time.setPrefColumnCount(5);
        Label hint = label("", "muted");
        VBox timing = new VBox(8, label("Дата и время", "task"), line(10, date, time));
        Runnable describe = () -> {
            int mode = repeat.getSelectionModel().getSelectedIndex();
            timing.setVisible(mode > 0);
            timing.setManaged(mode > 0);
            LocalDate day = date.getValue();
            if (day != null) hint.setText(switch (mode) {
                case 0 -> "2–3 раза в месяц в 12:00, интервал от 9 дней";
                case 4 -> "Ежедневно с выбранной даты · за 90 минут";
                case 2 -> "День недели: " + day.format(DateTimeFormatter.ofPattern("EEEE", ru));
                case 3 -> "Каждый месяц, " + day.getDayOfMonth() + "-го числа";
                default -> "Напоминание за 90 минут";
            });
        };
        repeat.setOnAction(e -> describe.run());
        date.setOnAction(e -> describe.run());
        int initialMode = selected == null ? 0 : 1;
        if (editing) {
            initialMode = 0;
            if (!original.schedule().isEmpty()) {
                String[] parts = original.schedule().split(":", 3);
                initialMode = List.of("", "D", "W", "M", "A").indexOf(parts[0]);
                date.setValue(parts[1].contains("-") ? LocalDate.parse(parts[1]) : original.occurrence());
                time.setText(parts[2]);
            }
        }
        repeat.getSelectionModel().select(initialMode);
        String initialSchedule = schedule(initialMode, date.getValue(), time.getText());
        describe.run();
        Label warning = label("", "warning");
        VBox form = new VBox(10, label("Название", "task"), name, label("Расписание", "task"), repeat, timing, hint, warning);
        form.setPrefSize(365, 305);
        boolean recurring = editing && original.recurring();
        CheckBox series = new CheckBox();
        series.setGraphic(label("Изменить всю серию", "task"));
        series.setAccessibleText("Изменить всю серию");
        if (recurring) {
            Task.Event item = original.event(key);
            LocalDate start = date.getValue();
            int mode = initialMode;
            name.setText(item.title());
            time.setText(item.time().toLocalTime().toString());
            Label scope = label("", "muted");
            scope.setWrapText(true);
            VBox recurrence = new VBox(8, label("Расписание", "task"), repeat);
            form.getChildren().setAll(series, scope, label("Название", "task"), name, recurrence, timing, hint, warning);
            form.setPrefHeight(410);
            Runnable switchScope = () -> {
                boolean all = series.isSelected();
                recurrence.setVisible(all);
                recurrence.setManaged(all);
                repeat.getSelectionModel().select(all ? mode : 1);
                LocalDate singleDay = item.time().toLocalDate();
                if (date.getValue().equals(all ? singleDay : start))
                    date.setValue(all ? start : singleDay);
                scope.setText(!all ? "Только за " + item.time().toLocalDate().format(dateFormat)
                        : original.edits().values().stream().allMatch(Task.Event::cancelled) ? "Изменятся все повторения"
                        : "Все отдельные правки серии будут заменены");
                describe.run();
            };
            series.setOnAction(e -> switchScope.run());
            switchScope.run();
        }
        pane.setContent(form);
        ButtonType save = new ButtonType(editing ? "Сохранить" : "Добавить", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(save, ButtonType.CANCEL);
        ((Button) pane.lookupButton(ButtonType.CANCEL)).setText("Отмена");
        pane.lookupButton(save).addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            try {
                if (name.getText().isBlank()) throw new IllegalArgumentException();
                String schedule = schedule(repeat.getSelectionModel().getSelectedIndex(), date.getValue(), time.getText());
                String title = name.getText().strip();
                if (recurring && !series.isSelected()) {
                    LocalDateTime when = date.getValue().atTime(LocalTime.parse(time.getText().strip()));
                    update(() -> service.editOne(original, new Task.Event(key, when, title)));
                } else if (editing) {
                    String revised = schedule.equals(initialSchedule) ? original.schedule() : schedule;
                    update(() -> service.edit(original, title, revised));
                } else {
                    filter = 0;
                    selected = null;
                    search.clear();
                    update(() -> service.add(title, schedule));
                }
            } catch (DateTimeException | IllegalArgumentException ex) {
                warning.setText("Проверь название, дату и время (ЧЧ:ММ)");
                e.consume();
            }
        });
        dialog.showAndWait();
    }

    static String schedule(int mode, LocalDate day, String input) {
        if (mode == 0) return "";
        if (day == null) throw new IllegalArgumentException();
        LocalTime time = LocalTime.parse(input.strip(),
                DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT));
        return switch (mode) {
            case 1 -> "D:" + day + ":" + time;
            case 4 -> "A:" + day + ":" + time;
            case 2 -> "W:" + day + ":" + time;
            case 3 -> "M:" + day + ":" + time;
            default -> throw new IllegalArgumentException();
        };
    }

    private interface Operation {
        void run() throws SQLException;
    }

    private void update(Operation operation) {
        update(operation, () -> {});
    }

    private void update(Operation operation, Runnable finish) {
        worker.execute(() -> {
            try {
                operation.run();
                List<Task> fresh = service.list();
                Platform.runLater(() -> {
                    tasks = fresh;
                    finish.run();
                    render();
                });
            } catch (SQLException ex) {
                Platform.runLater(() -> {
                    finish.run();
                    render();
                    error(ex);
                });
            }
        });
    }

    private void error(Exception ex) {
        Alert alert = new Alert(Alert.AlertType.ERROR, ex.getMessage());
        styleDialog(alert.getDialogPane());
        alert.setHeaderText("Не удалось загрузить или сохранить задачи");
        alert.showAndWait();
    }
}
