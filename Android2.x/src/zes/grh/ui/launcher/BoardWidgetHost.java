package zes.grh.ui.launcher;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;

/**
 * AppWidgetHost that inflates {@link BoardWidgetView} instances, so every hosted widget
 * stays registered in the host's view map and keeps receiving AppWidget updates
 * (clock ticks, refreshed content) for as long as its tile exists.
 *
 * Views are always built with {@code viewContext}: platform {@code createView} can pass
 * the host's Activity context with themed inflater hooks that interfere with RemoteViews.
 */
public class BoardWidgetHost extends AppWidgetHost {
    public interface ContextProvider {
        Context getViewContext();
    }

    private final ContextProvider viewContext;

    public BoardWidgetHost(Context context, int hostId, ContextProvider viewContext) {
        super(context, hostId);
        this.viewContext = viewContext;
    }

    @Override
    protected AppWidgetHostView onCreateView(Context context, int appWidgetId, AppWidgetProviderInfo info) {
        Context target = viewContext != null ? viewContext.getViewContext() : null;
        return new BoardWidgetView(target != null ? target : context);
    }
}
