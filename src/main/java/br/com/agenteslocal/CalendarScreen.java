package br.com.agenteslocal;

import br.com.agenteslocal.model.WorkspaceData.Project;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** Desktop agenda entry point. */
final class CalendarScreen {
    private CalendarScreen() { }

    static Node render(AgentManagerShell app, Project project) {
        if (app.calendarRemoteService == null) {
            VBox page = app.page();
            page.getChildren().addAll(app.heading("Agenda", "Eventos locais e agendas conectadas"),
                    app.label(app.calendarSetupError, "board-error"));
            return page;
        }
        if (app.calendarWorkspaceView == null || app.calendarWorkspaceView.project() != project)
            app.calendarWorkspaceView = new br.com.agenteslocal.calendar.CalendarWorkspaceView(project, app.stage,
                    app.calendarRemoteService, app.calendarWorkers,
                    () -> { if (app.screen.equals("calendar")) app.show("calendar"); }, app::save);
        return app.calendarWorkspaceView.render();
    }
}
