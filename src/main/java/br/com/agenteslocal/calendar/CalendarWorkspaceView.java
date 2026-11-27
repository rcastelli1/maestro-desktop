package br.com.agenteslocal.calendar;

import br.com.agenteslocal.model.WorkspaceData.CalendarAttendee;
import br.com.agenteslocal.model.WorkspaceData.CalendarEvent;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.window.ModalStyle;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.input.MouseButton;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.net.URI;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** Monthly agenda shared by local and connected calendars. */
public final class CalendarWorkspaceView {
    private static final Locale PT = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", PT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String[] MONTHS = {"Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez"};

    private final Project project;
    private final Stage owner;
    private final CalendarRemoteService remote;
    private final ExecutorService workers;
    private final Runnable changed;
    private final Runnable save;
    private final Map<String, CalendarRemoteService.Snapshot> snapshots = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();
    private final Map<String, YearMonth> loadedMonths = new HashMap<>();
    private final List<String> loading = new ArrayList<>();
    private YearMonth month = YearMonth.now();
    private LocalDate selected = LocalDate.now();
    private String connecting = "";
    private Future<?> connectionTask;

    public CalendarWorkspaceView(Project project, Stage owner, CalendarRemoteService remote,
                                 ExecutorService workers, Runnable changed, Runnable save) {
        this.project = project;
        this.owner = owner;
        this.remote = remote;
        this.workers = workers;
        this.changed = changed;
        this.save = save;
    }

    public Project project() { return project; }

    public Node render() {
        for (CalendarRemoteService.AccountRef account : remote.accountRefs("google"))
            refreshIfNeeded(account.key(), "google");
        refreshIfNeeded("microsoft", "microsoft");
        VBox page = new VBox(19);
        page.getStyleClass().addAll("page", "calendar-page");
        HBox header = new HBox(12, new VBox(2,
                label("AGENDA", "eyebrow"),
                label(capitalize(month.getMonth().getDisplayName(TextStyle.FULL, PT)) + " " + month.getYear(), "page-title")),
                grow(), button("«", "outline-button", () -> changeMonth(-12)),
                button("‹", "outline-button", () -> changeMonth(-1)),
                button("Hoje", "outline-button", this::today),
                button("›", "outline-button", () -> changeMonth(1)),
                button("»", "outline-button", () -> changeMonth(12)),
                button("+ Evento", "primary-button", () -> editLocalEvent(null)));
        header.setAlignment(Pos.CENTER_LEFT);
        page.getChildren().add(header);
        HBox monthButtons = new HBox(6);
        for (int index = 0; index < 12; index++) {
            int value = index + 1;
            Button item = button(MONTHS[index], month.getMonthValue() == value
                    ? "calendar-month selected" : "calendar-month", () -> selectMonth(value));
            monthButtons.getChildren().add(item);
        }
        page.getChildren().add(monthButtons);
        HBox workspace = new HBox(20, monthGrid(), sidePanel());
        HBox.setHgrow(workspace.getChildren().getFirst(), Priority.ALWAYS);
        VBox.setVgrow(workspace, Priority.ALWAYS);
        page.getChildren().add(workspace);
        return page;
    }

    private Node monthGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(5);
        grid.setVgap(6);
        grid.setMinWidth(0);
        grid.getStyleClass().add("calendar-grid");
        for (int column = 0; column < 7; column++) {
            String day = List.of("DOM", "SEG", "TER", "QUA", "QUI", "SEX", "SÁB").get(column);
            Label heading = label(day, "calendar-weekday");
            grid.add(heading, column, 0);
        }
        LocalDate first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        List<CalendarEvent> events = allEvents();
        for (int cell = 0; cell < 42; cell++) {
            LocalDate day = first.plusDays(cell);
            VBox tile = new VBox(5);
            tile.getStyleClass().add("calendar-day");
            tile.setMinWidth(0);
            tile.setMaxWidth(Double.MAX_VALUE);
            tile.setMinHeight(103);
            if (day.getMonthValue() != month.getMonthValue()) tile.getStyleClass().add("outside");
            if (day.equals(selected)) tile.getStyleClass().add("selected");
            if (day.equals(LocalDate.now())) tile.getStyleClass().add("today");
            tile.getChildren().add(label(String.valueOf(day.getDayOfMonth()), "calendar-day-number"));
            List<CalendarEvent> dayEvents = events.stream().filter(event -> occurs(event, day)).toList();
            for (CalendarEvent event : dayEvents.stream().limit(3).toList()) {
                Button chip = button(event.title, "calendar-event-chip " + event.provider,
                        () -> openDay(day));
                chip.setMinWidth(0);
                chip.setMaxWidth(Double.MAX_VALUE);
                tile.getChildren().add(chip);
            }
            if (dayEvents.size() > 3) tile.getChildren().add(label("+" + (dayEvents.size() - 3), "tiny-muted"));
            tile.setOnMouseClicked(click -> {
                if (click.getButton() != MouseButton.PRIMARY) return;
                if (insideButton(click.getPickResult().getIntersectedNode(), tile)) return;
                openDay(day);
            });
            tile.setOnContextMenuRequested(request -> {
                ContextMenu menu = new ContextMenu();
                menu.getStyleClass().add("calendar-day-menu");
                MenuItem details = new MenuItem("Ver detalhes");
                details.setOnAction(action -> openDay(day));
                MenuItem create = new MenuItem("Marcar evento");
                create.setOnAction(action -> {
                    selected = day;
                    month = YearMonth.from(day);
                    editLocalEvent(null);
                });
                menu.getItems().addAll(details, create);
                menu.show(tile, request.getScreenX(), request.getScreenY());
                request.consume();
            });
            grid.add(tile, cell % 7, cell / 7 + 1);
        }
        for (int column = 0; column < 7; column++) {
            javafx.scene.layout.ColumnConstraints constraint = new javafx.scene.layout.ColumnConstraints();
            constraint.setPercentWidth(100.0 / 7);
            constraint.setMinWidth(0);
            constraint.setFillWidth(true);
            grid.getColumnConstraints().add(constraint);
        }
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setMinWidth(0);
        scroll.getStyleClass().add("calendar-grid-scroll");
        HBox.setHgrow(scroll, Priority.ALWAYS);
        return scroll;
    }

    private Node sidePanel() {
        VBox panel = new VBox(16);
        panel.getStyleClass().add("calendar-side");
        panel.setMinWidth(0);
        VBox day = box();
        day.getChildren().addAll(label(selected.getDayOfWeek().getDisplayName(TextStyle.FULL, PT).toUpperCase(PT), "eyebrow"),
                label(capitalize(DATE.format(selected)), "section-title"));
        List<CalendarEvent> selectedEvents = allEvents().stream().filter(event -> occurs(event, selected)).toList();
        if (selectedEvents.isEmpty()) day.getChildren().add(label("Nenhum evento neste dia.", "muted"));
        for (CalendarEvent event : selectedEvents) {
            Button open = button((event.allDay ? "Dia inteiro" : time(event.start)) + " · " + event.calendarName
                    + "\n" + event.title, "calendar-day-event " + event.provider, () -> showEventDetails(event));
            open.setWrapText(true);
            open.setMinWidth(0);
            open.setMaxWidth(Double.MAX_VALUE);
            day.getChildren().add(open);
        }
        panel.getChildren().add(day);
        VBox sources = box();
        sources.getChildren().add(label("ONDE CONECTAR", "eyebrow"));
        sources.getChildren().add(source("maestro", "Maestro", "Neste computador", true));
        sources.getChildren().add(source("google", "Google Agenda", "Contas pessoais e corporativas", project.googleCalendarEnabled));
        sources.getChildren().add(source("microsoft", "Microsoft Outlook / Teams", "Calendário Microsoft 365", project.microsoftCalendarEnabled));
        if (remote.connected("google")) {
            sources.getChildren().add(button("+ Conectar outra conta Google", "outline-button", () -> configureConnection("google")));
            for (CalendarRemoteService.AccountRef account : remote.accountRefs("google"))
                sources.getChildren().add(googleAccountRow(account));
        }
        for (String key : loading) sources.getChildren().add(label("Atualizando " + accountLabel(key) + "...", "tiny-muted"));
        for (Map.Entry<String, String> problem : errors.entrySet()) {
            sources.getChildren().add(label(accountLabel(problem.getKey()) + ": " + problem.getValue(), "board-error"));
        }
        if (project.googleCalendarEnabled || project.microsoftCalendarEnabled)
            sources.getChildren().add(button("Atualizar agendas", "outline-button", () -> {
                loadedMonths.clear();
                changed.run();
            }));
        sources.getChildren().add(label("Você pode criar eventos nas agendas Google com permissão de escrita. Outlook e Teams permanecem somente leitura.", "tiny-muted"));
        panel.getChildren().add(sources);
        ScrollPane scroll = new ScrollPane(panel);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefWidth(340);
        scroll.setMinWidth(340);
        scroll.setMaxWidth(340);
        scroll.getStyleClass().add("calendar-side-scroll");
        return scroll;
    }

    private Node source(String provider, String title, String detail, boolean enabled) {
        HBox row = new HBox(9);
        row.getStyleClass().add("calendar-source");
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        Node icon = CalendarSourceIcon.create(provider);
        VBox text = new VBox(3, label(title, "card-title"), label(detail, "tiny-muted"));
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        row.getChildren().addAll(icon, text, grow());
        if (provider.equals("maestro")) row.getChildren().add(label("Ativo", "board-assignee"));
        else if (provider.equals(connecting))
            row.getChildren().add(button("Cancelar", "outline-button", this::cancelConnection));
        else if (!remote.connected(provider))
            row.getChildren().add(button("Conectar", "primary-button", () -> configureConnection(provider)));
        else if (!enabled)
            row.getChildren().add(button("Mostrar", "outline-button", () -> setEnabled(provider, true)));
        else row.getChildren().add(button("Ocultar", "outline-button", () -> setEnabled(provider, false)));
        row.setOnMouseClicked(click -> {
            if (insideButton(click.getPickResult().getIntersectedNode(), row)) return;
            showCalendarDetails(provider, title);
        });
        return row;
    }

    private Node googleAccountRow(CalendarRemoteService.AccountRef account) {
        HBox row = new HBox(7);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("calendar-source");
        row.setMinWidth(0);
        Label name = label(account.label(), "tiny-muted");
        name.setMinWidth(0);
        name.setMaxWidth(172);
        row.getChildren().addAll(CalendarSourceIcon.create("google"), name, grow(),
                button("Ver", "outline-button", () -> showGoogleAccountDetails(account)));
        return row;
    }

    private String accountLabel(String key) {
        return remote.accountRefs("google").stream().filter(account -> account.key().equals(key))
                .map(CalendarRemoteService.AccountRef::label).findFirst().orElse(key);
    }

    private List<CalendarEvent> allEvents() {
        List<CalendarEvent> events = new ArrayList<>(project.calendarEvents);
        if (project.googleCalendarEnabled)
            for (CalendarRemoteService.AccountRef account : remote.accountRefs("google")) {
                CalendarRemoteService.Snapshot snapshot = snapshots.get(account.key());
                if (snapshot != null) events.addAll(snapshot.events());
            }
        if (project.microsoftCalendarEnabled && snapshots.containsKey("microsoft"))
            events.addAll(snapshots.get("microsoft").events());
        events.sort(Comparator.comparing(event -> event.start));
        return events;
    }

    private void openDay(LocalDate day) {
        selected = day;
        month = YearMonth.from(day);
        changed.run();
        Platform.runLater(() -> showDayDetails(day));
    }

    private void showDayDetails(LocalDate day) {
        Dialog<ButtonType> dialog = detailDialog(capitalize(DATE.format(day)));
        dialog.getDialogPane().setPrefWidth(610);
        List<CalendarEvent> events = allEvents().stream().filter(event -> occurs(event, day)).toList();
        VBox body = new VBox(12);
        body.getStyleClass().add("calendar-detail-body");
        body.getChildren().addAll(
                label(day.getDayOfWeek().getDisplayName(TextStyle.FULL, PT).toUpperCase(PT), "eyebrow"),
                label(capitalize(DATE.format(day)), "section-title"),
                label(events.size() + (events.size() == 1 ? " evento neste dia" : " eventos neste dia"), "muted"));
        if (events.isEmpty()) body.getChildren().add(label("Nenhum evento marcado para este dia.", "muted"));
        for (CalendarEvent event : events) {
            VBox card = new VBox(8);
            card.getStyleClass().addAll("calendar-day-modal-event", event.provider);
            Label source = label(providerName(event.provider) + " · " + event.calendarName, "tiny-muted");
            Label title = label(event.title, "card-title");
            String interval = event.allDay ? "Dia inteiro" : time(event.start) + "–" + time(event.end);
            card.getChildren().addAll(source, title, label(interval, "calendar-day-modal-time"));
            if (!event.description.isBlank()) {
                Label preview = label(event.description, "muted");
                preview.setMaxHeight(42);
                card.getChildren().add(preview);
            }
            Button details = button("Detalhes", "outline-button", () -> {
                dialog.close();
                Platform.runLater(() -> showEventDetails(event));
            });
            HBox actions = new HBox(8, details);
            CalendarRemoteService.CalendarInfo google = editableGoogleCalendar(event);
            if (event.provider.equals("maestro") || google != null) {
                actions.getChildren().addAll(
                        button("Editar", "outline-button", () -> {
                            dialog.close();
                            Platform.runLater(() -> editLocalEvent(event));
                        }),
                        button("Remover", "danger-button", () -> {
                            dialog.close();
                            Platform.runLater(() -> removeEvent(event));
                        }));
            } else actions.getChildren().add(label("Somente leitura", "tiny-muted"));
            card.getChildren().add(actions);
            body.getChildren().add(card);
        }
        body.getChildren().add(button("+ Marcar evento neste dia", "outline-button", () -> {
            dialog.close();
            selected = day;
            Platform.runLater(() -> editLocalEvent(null));
        }));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(Math.min(560, 205 + events.size() * 142));
        dialog.getDialogPane().setContent(scroll);
        dialog.showAndWait();
    }

    private CalendarRemoteService.CalendarInfo editableGoogleCalendar(CalendarEvent event) {
        if (!"google".equals(event.provider)) return null;
        for (CalendarRemoteService.AccountRef account : remote.accountRefs("google")) {
            if (!account.canWrite()) continue;
            CalendarRemoteService.Snapshot snapshot = snapshots.get(account.key());
            if (snapshot == null) continue;
            for (CalendarRemoteService.CalendarInfo calendar : snapshot.calendars())
                if (calendar.writable() && event.id.startsWith(account.key() + ":" + calendar.id() + ":"))
                    return calendar;
        }
        return null;
    }

    private void removeEvent(CalendarEvent event) {
        if (!confirm("Remover evento", "Remover “" + event.title + "” da agenda?")) return;
        if ("maestro".equals(event.provider)) {
            project.calendarEvents.removeIf(item -> item.id.equals(event.id));
            save.run();
            changed.run();
            return;
        }
        CalendarRemoteService.CalendarInfo calendar = editableGoogleCalendar(event);
        if (calendar == null) {
            error("Remover evento", "Esta agenda não permite remover eventos pelo Maestro.");
            return;
        }
        loading.add(calendar.accountKey());
        changed.run();
        workers.submit(() -> {
            String failure = "";
            try { remote.deleteGoogleEvent(calendar, event); }
            catch (Exception problem) { failure = problem.getMessage() == null ? "Não foi possível remover o evento." : problem.getMessage(); }
            String result = failure;
            Platform.runLater(() -> {
                loading.remove(calendar.accountKey());
                if (result.isBlank()) {
                    snapshots.remove(calendar.accountKey());
                    loadedMonths.remove(calendar.accountKey());
                    changed.run();
                } else {
                    changed.run();
                    error("Remover evento", result);
                }
            });
        });
    }

    private void changeMonth(int months) {
        month = month.plusMonths(months);
        selected = month.atDay(1);
        changed.run();
    }

    private void selectMonth(int value) {
        month = YearMonth.of(month.getYear(), value);
        selected = month.atDay(1);
        changed.run();
    }

    private void today() { selected = LocalDate.now(); month = YearMonth.from(selected); changed.run(); }

    private void setEnabled(String provider, boolean value) {
        if (provider.equals("google")) project.googleCalendarEnabled = value;
        if (provider.equals("microsoft")) project.microsoftCalendarEnabled = value;
        save.run();
        changed.run();
    }

    private void refreshIfNeeded(String key, String provider) {
        boolean enabled = provider.equals("google") ? project.googleCalendarEnabled : project.microsoftCalendarEnabled;
        if (!enabled || !remote.accountRefs(provider).stream().anyMatch(account -> account.key().equals(key))
                || loading.contains(key) || month.equals(loadedMonths.get(key))) return;
        loading.add(key);
        YearMonth requested = month;
        LocalDate from = requested.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        LocalDate to = from.plusDays(42);
        workers.submit(() -> {
            CalendarRemoteService.Snapshot snapshot = null;
            String failure = "";
            try { snapshot = remote.load(key, from, to); }
            catch (Exception error) { failure = error.getMessage(); }
            CalendarRemoteService.Snapshot ready = snapshot;
            String message = failure;
            Platform.runLater(() -> {
                loading.remove(key);
                if (ready != null) {
                    snapshots.put(key, ready);
                    loadedMonths.put(key, requested);
                    errors.remove(key);
                } else {
                    loadedMonths.put(key, requested);
                    errors.put(key, message);
                }
                changed.run();
            });
        });
    }

    private void configureConnection(String provider) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(provider.equals("google") ? "Conectar Google Agenda" : "Conectar Microsoft Outlook");
        dialog.initOwner(owner);
        ButtonType connect = new ButtonType("Abrir login", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, connect);
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(540);
        TextField id = new TextField();
        id.setPromptText("ID do aplicativo OAuth (client ID)");
        id.getStyleClass().add("input-field");
        PasswordField secret = new PasswordField();
        secret.setPromptText("Segredo do cliente OAuth, se exigido pelo Google");
        secret.getStyleClass().add("input-field");
        String instructions = provider.equals("google")
                ? "Use um cliente OAuth do tipo Aplicativo para computador com a API Google Calendar ativa. Para contas diferentes, autorize ambas no Google Cloud ou use um client ID por conta."
                : "No Microsoft Entra, registre um aplicativo para contas pessoais e organizacionais, adicione a plataforma Aplicativos móveis e desktop com redirecionamento http://localhost/maestro-calendar-auth e permita Calendars.Read.";
        Label error = label("", "board-error");
        VBox content = new VBox(13, label(instructions, "muted"), label("CLIENT ID", "eyebrow"), id);
        if (provider.equals("google"))
            content.getChildren().addAll(label("SEGREDO DO CLIENTE (OPCIONAL)", "eyebrow"), secret);
        content.getChildren().addAll(error,
                label("A autorização abre no navegador. Sua senha não é enviada ao Maestro. O Google solicitará acesso de leitura às agendas e de criação de eventos.", "tiny-muted"));
        content.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(content);
        ((Button) dialog.getDialogPane().lookupButton(connect)).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (id.getText().isBlank()) { error.setText("Informe o client ID."); event.consume(); }
        });
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != connect) return;
        connecting = provider;
        changed.run();
        String clientId = id.getText().strip();
        String clientSecret = provider.equals("google") ? secret.getText().strip() : "";
        connectionTask = workers.submit(() -> {
            String failure = "";
            String connectedKey = "";
            try { connectedKey = remote.connect(provider, clientId, clientSecret); }
            catch (Exception problem) { failure = problem.getMessage(); }
            String message = failure;
            String key = connectedKey;
            Platform.runLater(() -> {
                if (!provider.equals(connecting)) return;
                connecting = "";
                if (message.isBlank()) {
                    setEnabled(provider, true);
                    loadedMonths.remove(key);
                } else {
                    errors.put(provider, message);
                    changed.run();
                }
            });
        });
    }

    private void cancelConnection() {
        if (connectionTask != null) connectionTask.cancel(true);
        connecting = "";
        changed.run();
    }

    private void disconnect(String provider) {
        if (!confirm("Desconectar conta", "Remover a autorização da agenda " + provider + " deste computador?")) return;
        try {
            remote.disconnect(provider);
            snapshots.remove(provider);
            loadedMonths.remove(provider);
            errors.remove(provider);
            String group = provider.startsWith("google") ? "google" : provider;
            if (!remote.connected(group)) setEnabled(group, false);
            else changed.run();
        } catch (Exception error) { error("Desconectar agenda", error.getMessage()); }
    }

    private void showCalendarDetails(String provider, String title) {
        if (provider.equals("google")) {
            showGoogleAccounts();
            return;
        }
        Dialog<ButtonType> dialog = detailDialog(title);
        VBox body = new VBox(12);
        body.getStyleClass().add("calendar-detail-body");
        body.getChildren().add(label(provider.equals("maestro") ? "Eventos neste projeto" :
                "Calendários da conta · somente leitura", "muted"));
        List<CalendarRemoteService.CalendarInfo> calendars = provider.equals("maestro") ? List.of() :
                snapshots.containsKey(provider) ? snapshots.get(provider).calendars() : List.of();
        if (provider.equals("maestro")) {
            body.getChildren().add(label(project.calendarEvents.size() + " eventos locais", "card-title"));
            addEventList(body, dialog, project.calendarEvents);
        }
        else if (!remote.connected(provider)) body.getChildren().add(label("Conta não conectada.", "muted"));
        else if (calendars.isEmpty()) body.getChildren().add(label("Nenhum calendário carregado. Use Atualizar agendas.", "muted"));
        for (CalendarRemoteService.CalendarInfo calendar : calendars) {
            List<CalendarEvent> calendarEvents = snapshots.get(provider).events().stream()
                    .filter(event -> event.id.startsWith(provider + ":" + calendar.id() + ":")).toList();
            body.getChildren().add(label(calendar.name() + " · " + calendarEvents.size() + " eventos neste período", "calendar-calendar-row"));
            addEventList(body, dialog, calendarEvents);
        }
        if (!provider.equals("maestro") && remote.connected(provider))
            body.getChildren().add(button("Desconectar conta", "danger-button", () -> {
                dialog.close();
                Platform.runLater(() -> disconnect(provider));
            }));
        dialog.getDialogPane().setContent(new ScrollPane(body) {{ setFitToWidth(true); setPrefViewportHeight(360); }});
        dialog.showAndWait();
    }

    private void showGoogleAccounts() {
        Dialog<ButtonType> dialog = detailDialog("Contas Google");
        VBox body = new VBox(12, label("Agendas pessoais e corporativas", "muted"));
        body.getStyleClass().add("calendar-detail-body");
        for (CalendarRemoteService.AccountRef account : remote.accountRefs("google"))
            body.getChildren().add(button(account.label(), "outline-button", () -> {
                dialog.close();
                Platform.runLater(() -> showGoogleAccountDetails(account));
            }));
        body.getChildren().add(button("+ Conectar outra conta", "primary-button", () -> {
            dialog.close();
            Platform.runLater(() -> configureConnection("google"));
        }));
        dialog.getDialogPane().setContent(body);
        dialog.showAndWait();
    }

    private void showGoogleAccountDetails(CalendarRemoteService.AccountRef account) {
        Dialog<ButtonType> dialog = detailDialog(account.label());
        VBox body = new VBox(12);
        body.getStyleClass().add("calendar-detail-body");
        body.getChildren().add(label(account.canWrite() ? "Eventos podem ser criados nas agendas com permissão de escrita."
                : "Conexão antiga: reconecte esta conta para poder criar eventos.", "muted"));
        CalendarRemoteService.Snapshot snapshot = snapshots.get(account.key());
        if (snapshot == null) body.getChildren().add(label("Atualize as agendas para ver os calendários.", "muted"));
        else for (CalendarRemoteService.CalendarInfo calendar : snapshot.calendars()) {
            List<CalendarEvent> items = snapshot.events().stream()
                    .filter(event -> event.id.startsWith(account.key() + ":" + calendar.id() + ":")).toList();
            String permission = account.canWrite() && calendar.writable() ? " · Pode criar eventos" : " · Somente leitura";
            body.getChildren().add(label(calendar.name() + permission + " · " + items.size() + " eventos neste período",
                    "calendar-calendar-row"));
            addEventList(body, dialog, items);
        }
        if (!account.canWrite()) body.getChildren().add(button("Reconectar para criar eventos", "outline-button", () -> {
            dialog.close();
            Platform.runLater(() -> configureConnection("google"));
        }));
        body.getChildren().add(button("Desconectar esta conta", "danger-button", () -> {
            dialog.close();
            Platform.runLater(() -> disconnect(account.key()));
        }));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(400);
        dialog.getDialogPane().setContent(scroll);
        dialog.showAndWait();
    }

    private void addEventList(VBox body, Dialog<ButtonType> parent, List<CalendarEvent> events) {
        for (CalendarEvent event : events.stream().sorted(Comparator.comparing(item -> item.start)).toList()) {
            Button open = button(date(event.start) + " · " + event.title, "calendar-list-event", () -> {
                parent.close();
                Platform.runLater(() -> showEventDetails(event));
            });
            open.setMaxWidth(Double.MAX_VALUE);
            body.getChildren().add(open);
        }
    }

    private void showEventDetails(CalendarEvent event) {
        Dialog<ButtonType> dialog = detailDialog(event.title);
        VBox body = new VBox(13);
        body.getStyleClass().add("calendar-detail-body");
        body.getChildren().add(label(event.calendarName + " · " + providerName(event.provider), "muted"));
        if (event.provider.equals("google")) {
            String account = remote.accountRefs("google").stream()
                    .filter(item -> event.id.startsWith(item.key() + ":"))
                    .map(CalendarRemoteService.AccountRef::label).findFirst().orElse("");
            if (!account.isBlank()) body.getChildren().add(detailRow("Conta Google", account));
        }
        String period;
        if (event.allDay) {
            period = "Dia inteiro · " + date(event.start);
            try {
                LocalDate last = LocalDate.parse(event.end).minusDays(1);
                if (last.isAfter(LocalDate.parse(event.start))) period += " até " + capitalize(DATE.format(last));
            } catch (RuntimeException ignored) { }
        } else {
            period = date(event.start) + " · " + time(event.start) + "–" + time(event.end);
            if (!date(event.start).equals(date(event.end))) period += " (termina em " + date(event.end) + ")";
        }
        body.getChildren().add(label(period, "section-title"));
        if (!event.recurrence.isBlank()) body.getChildren().add(detailRow("Repetição", event.recurrence));
        if (!event.location.isBlank()) body.getChildren().add(detailRow("Local", event.location));
        if (!event.description.isBlank()) body.getChildren().add(detailRow("Descrição", event.description));
        if (!event.meetingUrl.isBlank()) {
            body.getChildren().add(detailRow("Reunião", event.meetingUrl));
            body.getChildren().add(button("Entrar na reunião ↗", "outline-button", () -> openWebLink(event.meetingUrl)));
        }
        if (!event.dialIn.isBlank()) body.getChildren().add(detailRow("Participar por telefone", event.dialIn));
        if (!event.eventUrl.isBlank())
            body.getChildren().add(button("Abrir no calendário ↗", "outline-button", () -> openWebLink(event.eventUrl)));
        if (!event.attendees.isEmpty()) {
            body.getChildren().add(label("PARTICIPANTES · " + event.attendees.size(), "eyebrow"));
            for (CalendarAttendee attendee : event.attendees) {
                String name = attendee.name.isBlank() ? attendee.email : attendee.name;
                String meta = attendee.email + (attendee.organizer ? " · Organizador" : "")
                        + (attendee.status.isBlank() ? "" : " · " + attendeeStatus(attendee.status));
                body.getChildren().add(new VBox(2, label(name, "card-title"), label(meta, "tiny-muted")));
            }
        }
        if (event.provider.equals("maestro") || editableGoogleCalendar(event) != null) {
            HBox actions = new HBox(8,
                    button("Editar evento", "outline-button", () -> {
                        dialog.close();
                        Platform.runLater(() -> editLocalEvent(event));
                    }),
                    button("Remover", "danger-button", () -> {
                        dialog.close();
                        Platform.runLater(() -> removeEvent(event));
                    }));
            body.getChildren().add(actions);
        }
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(500);
        dialog.getDialogPane().setContent(scroll);
        dialog.showAndWait();
    }

    private Node detailRow(String title, String value) {
        return new VBox(4, label(title.toUpperCase(PT), "eyebrow"),
                new CalendarLinkText(value, this::openWebLink));
    }

    private Dialog<ButtonType> detailDialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(530);
        return dialog;
    }

    private void openWebLink(String url) {
        try {
            if (!CalendarLinkText.isWebLink(url)) throw new IllegalArgumentException("Link inválido.");
            URI link = URI.create(url);
            Desktop.getDesktop().browse(link);
        } catch (Exception invalid) { error("Abrir link", "Não foi possível abrir o link do evento."); }
    }

    private static String attendeeStatus(String status) {
        return switch (status.toLowerCase(Locale.ROOT)) {
            case "accepted", "accept" -> "Confirmado";
            case "declined", "decline" -> "Recusou";
            case "tentative", "tentativelyaccepted" -> "Talvez";
            case "needsaction", "none", "notresponded" -> "Aguardando resposta";
            default -> status;
        };
    }

    private static String providerName(String provider) {
        return switch (provider) {
            case "google" -> "Google Agenda";
            case "microsoft" -> "Microsoft Outlook / Teams";
            default -> "Maestro";
        };
    }

    private static String date(String iso) {
        try {
            LocalDate value = iso.length() == 10 ? LocalDate.parse(iso) :
                    Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate();
            return capitalize(DATE.format(value));
        } catch (RuntimeException invalid) { return iso; }
    }

    private boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title);
        alert.initOwner(owner);
        ModalStyle.apply(alert);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void error(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        alert.setTitle(title);
        alert.initOwner(owner);
        ModalStyle.apply(alert);
        alert.showAndWait();
    }

    private void editLocalEvent(CalendarEvent existing) {
        CalendarRemoteService.CalendarInfo remoteTarget = existing != null && "google".equals(existing.provider)
                ? editableGoogleCalendar(existing) : null;
        if (existing != null && "google".equals(existing.provider) && remoteTarget == null) {
            error("Editar evento", "Esta agenda Google não permite editar eventos pelo Maestro.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? "Novo evento" : "Editar evento");
        dialog.initOwner(owner);
        ButtonType saveButton = new ButtonType("Salvar", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, saveButton);
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(560);

        LocalDate first = existing == null ? selected : eventDate(existing.start, existing.allDay);
        LocalDate last = existing == null ? first : eventDate(existing.end, existing.allDay);
        if (existing != null && existing.allDay && last.isAfter(first)) last = last.minusDays(1);
        TextField title = input(existing == null ? "" : existing.title, "Título do evento");
        TextArea description = area(existing == null ? "" : existing.description, "Descrição", 4);
        TextField location = input(existing == null ? "" : existing.location, "Local ou endereço");
        DatePicker startDate = new DatePicker(first);
        TextField startTime = input(existing == null || existing.allDay ? "09:00" : time(existing.start), "HH:mm");
        DatePicker endDate = new DatePicker(last);
        TextField endTime = input(existing == null || existing.allDay ? "10:00" : time(existing.end), "HH:mm");
        CheckBox allDay = new CheckBox("Dia inteiro");
        allDay.setSelected(existing != null && existing.allDay);
        startTime.setDisable(allDay.isSelected());
        endTime.setDisable(allDay.isSelected());
        allDay.selectedProperty().addListener((obs, old, selectedValue) -> {
            startTime.setDisable(selectedValue);
            endTime.setDisable(selectedValue);
        });
        TextArea attendees = area(existing == null ? "" : existing.attendees.stream()
                .filter(person -> !person.organizer).map(person -> person.email).filter(email -> !email.isBlank())
                .reduce((left, right) -> left + "\n" + right).orElse(""), "Um e-mail por linha", 2);
        Label validation = label("", "board-error");
        VBox body = new VBox(10, label("TÍTULO", "eyebrow"), title,
                label("DESCRIÇÃO", "eyebrow"), description,
                label("LOCAL", "eyebrow"), location,
                allDay, label("INÍCIO", "eyebrow"), new HBox(8, startDate, startTime),
                label("FIM", "eyebrow"), new HBox(8, endDate, endTime),
                label("PARTICIPANTES (OPCIONAL)", "eyebrow"), attendees, validation);
        body.getStyleClass().add("calendar-detail-body");
        CheckBox localTarget = new CheckBox("Maestro · neste computador");
        Map<CalendarRemoteService.CalendarInfo, CheckBox> googleTargets = new java.util.LinkedHashMap<>();
        if (existing == null) {
            VBox targets = new VBox(8, label("SALVAR EM", "eyebrow"), localTarget);
            for (CalendarRemoteService.AccountRef account : remote.accountRefs("google")) {
                CalendarRemoteService.Snapshot snapshot = snapshots.get(account.key());
                if (snapshot == null || !account.canWrite()) continue;
                for (CalendarRemoteService.CalendarInfo calendar : snapshot.calendars()) {
                    if (!calendar.writable()) continue;
                    CheckBox choice = new CheckBox(account.label() + " · " + calendar.name());
                    targets.getChildren().add(choice);
                    googleTargets.put(calendar, choice);
                }
            }
            localTarget.setSelected(googleTargets.isEmpty());
            if (remote.connected("google") && googleTargets.isEmpty())
                targets.getChildren().add(label("Atualize as agendas ou reconecte a conta Google para criar eventos nelas.", "tiny-muted"));
            targets.getChildren().add(label("Se houver participantes, o Google poderá enviar convites a eles.", "tiny-muted"));
            body.getChildren().add(0, targets);
        }
        if (existing != null) body.getChildren().add(button("Remover evento", "danger-button", () -> {
            dialog.close();
            Platform.runLater(() -> removeEvent(existing));
        }));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(560);
        dialog.getDialogPane().setContent(scroll);
        Button saveControl = (Button) dialog.getDialogPane().lookupButton(saveButton);
        saveControl.addEventFilter(javafx.event.ActionEvent.ACTION, action -> {
            try {
                validateLocal(title.getText(), startDate.getValue(), startTime.getText(),
                        endDate.getValue(), endTime.getText(), allDay.isSelected());
                if (existing == null && !localTarget.isSelected()
                        && googleTargets.values().stream().noneMatch(CheckBox::isSelected))
                    throw new IllegalArgumentException("Escolha pelo menos uma agenda para salvar o evento.");
                validation.setText("");
            } catch (IllegalArgumentException invalid) {
                validation.setText(invalid.getMessage());
                action.consume();
            }
        });
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != saveButton) return;
        CalendarEvent event = new CalendarEvent();
        event.title = title.getText().strip();
        event.description = description.getText().strip();
        event.location = location.getText().strip();
        event.allDay = allDay.isSelected();
        event.start = event.allDay ? startDate.getValue().toString() :
                dateTime(startDate.getValue(), startTime.getText()).toInstant().toString();
        event.end = event.allDay ? endDate.getValue().plusDays(1).toString() :
                dateTime(endDate.getValue(), endTime.getText()).toInstant().toString();
        event.calendarName = existing == null ? "Maestro" : existing.calendarName;
        event.provider = existing == null ? "maestro" : existing.provider;
        event.attendees = new ArrayList<>();
        for (String entry : attendees.getText().split("[,;\\n]")) {
            String email = entry.strip();
            if (email.isBlank()) continue;
            CalendarAttendee person = new CalendarAttendee();
            person.email = email;
            event.attendees.add(person);
        }
        selected = startDate.getValue();
        month = YearMonth.from(selected);
        if (remoteTarget != null) {
            updateGoogleEvent(existing, event, remoteTarget);
            return;
        }
        if (existing != null) {
            existing.title = event.title;
            existing.description = event.description;
            existing.location = event.location;
            existing.allDay = event.allDay;
            existing.start = event.start;
            existing.end = event.end;
            existing.attendees = event.attendees;
        } else if (localTarget.isSelected()) project.calendarEvents.add(event);
        if (existing != null || localTarget.isSelected()) save.run();
        changed.run();
        if (existing == null) {
            List<CalendarRemoteService.CalendarInfo> targets = googleTargets.entrySet().stream()
                    .filter(entry -> entry.getValue().isSelected()).map(Map.Entry::getKey).toList();
            if (!targets.isEmpty()) createGoogleEvents(event, targets);
        }
    }

    private void updateGoogleEvent(CalendarEvent original, CalendarEvent changes,
                                   CalendarRemoteService.CalendarInfo calendar) {
        loading.add(calendar.accountKey());
        changed.run();
        workers.submit(() -> {
            String failure = "";
            try { remote.updateGoogleEvent(calendar, original, changes); }
            catch (Exception problem) { failure = problem.getMessage() == null ? "Não foi possível editar o evento." : problem.getMessage(); }
            String result = failure;
            Platform.runLater(() -> {
                loading.remove(calendar.accountKey());
                if (result.isBlank()) {
                    snapshots.remove(calendar.accountKey());
                    loadedMonths.remove(calendar.accountKey());
                    changed.run();
                } else {
                    changed.run();
                    error("Editar evento", result);
                }
            });
        });
    }

    private void createGoogleEvents(CalendarEvent event, List<CalendarRemoteService.CalendarInfo> targets) {
        workers.submit(() -> {
            List<String> success = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            List<CalendarRemoteService.CalendarInfo> failedTargets = new ArrayList<>();
            for (CalendarRemoteService.CalendarInfo calendar : targets) {
                String name = accountLabel(calendar.accountKey()) + " · " + calendar.name();
                try {
                    remote.createGoogleEvent(calendar, event);
                    success.add(name);
                } catch (Exception problem) {
                    failures.add(name + ": " + problem.getMessage());
                    failedTargets.add(calendar);
                }
            }
            Platform.runLater(() -> {
                for (CalendarRemoteService.CalendarInfo calendar : targets) loadedMonths.remove(calendar.accountKey());
                changed.run();
                String message = (success.isEmpty() ? "" : "Criado em:\n" + String.join("\n", success))
                        + (failures.isEmpty() ? "" : "\nNão criado em:\n" + String.join("\n", failures));
                ButtonType retry = new ButtonType("Tentar novamente", ButtonBar.ButtonData.OK_DONE);
                Alert result = new Alert(failures.isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING,
                        message.strip(), failures.isEmpty() ? new ButtonType[]{ButtonType.OK}
                                : new ButtonType[]{ButtonType.CANCEL, retry});
                result.setTitle(failures.isEmpty() ? "Evento criado" : "Criação parcial do evento");
                result.initOwner(owner);
                ModalStyle.apply(result);
                if (result.showAndWait().orElse(ButtonType.CANCEL) == retry)
                    createGoogleEvents(event, failedTargets);
            });
        });
    }

    private static void validateLocal(String title, LocalDate start, String startTime,
                                      LocalDate end, String endTime, boolean allDay) {
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Informe o título do evento.");
        if (start == null || end == null) throw new IllegalArgumentException("Informe as duas datas.");
        if (end.isBefore(start)) throw new IllegalArgumentException("O fim deve ser posterior ao início.");
        if (!allDay && !dateTime(end, endTime).isAfter(dateTime(start, startTime)))
            throw new IllegalArgumentException("O horário de fim deve ser posterior ao início.");
    }

    private static ZonedDateTime dateTime(LocalDate date, String text) {
        try { return date.atTime(LocalTime.parse(text.strip(), TIME)).atZone(ZoneId.systemDefault()); }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("Informe o horário como HH:mm."); }
    }

    private static LocalDate eventDate(String iso, boolean allDay) {
        try { return allDay ? LocalDate.parse(iso) : Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate(); }
        catch (RuntimeException invalid) { return LocalDate.now(); }
    }

    private TextField input(String value, String prompt) {
        TextField field = new TextField(value);
        field.setPromptText(prompt);
        field.getStyleClass().add("input-field");
        return field;
    }

    private TextArea area(String value, String prompt, int rows) {
        TextArea area = new TextArea(value);
        area.setPromptText(prompt);
        area.setPrefRowCount(rows);
        area.setWrapText(true);
        area.getStyleClass().add("input-area");
        return area;
    }

    static boolean occurs(CalendarEvent event, LocalDate day) {
        try {
            if (event.allDay) {
                LocalDate start = LocalDate.parse(event.start);
                LocalDate end = event.end.isBlank() ? start.plusDays(1) : LocalDate.parse(event.end);
                return !day.isBefore(start) && day.isBefore(end);
            }
            Instant start = Instant.parse(event.start);
            Instant end = event.end.isBlank() ? start.plusSeconds(60) : Instant.parse(event.end);
            Instant dayStart = day.atStartOfDay(ZoneId.systemDefault()).toInstant();
            Instant dayEnd = day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant();
            return start.isBefore(dayEnd) && end.isAfter(dayStart);
        } catch (RuntimeException invalid) { return false; }
    }

    private static boolean insideButton(Node target, Node stop) {
        for (Node current = target; current != null && current != stop; current = current.getParent())
            if (current instanceof Button) return true;
        return false;
    }

    private static String time(String iso) {
        try { return TIME.format(Instant.parse(iso).atZone(ZoneId.systemDefault())); }
        catch (RuntimeException invalid) { return ""; }
    }

    private VBox box() { VBox box = new VBox(12); box.getStyleClass().add("calendar-panel"); return box; }
    private Label label(String value, String style) { Label label = new Label(value); label.getStyleClass().addAll(style.split(" ")); label.setWrapText(true); return label; }
    private Button button(String title, String style, Runnable action) {
        Button button = new Button(title); button.getStyleClass().addAll(style.split(" "));
        button.setOnAction(event -> action.run()); return button;
    }
    private Region grow() { Region node = new Region(); HBox.setHgrow(node, Priority.ALWAYS); return node; }
    private static String capitalize(String value) { return value.isEmpty() ? value : value.substring(0, 1).toUpperCase(PT) + value.substring(1); }
}
