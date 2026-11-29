package app.organicmaps.routing.ev;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import app.organicmaps.R;
import org.junit.Test;

public class EvRoutePanelTest
{
  @Test
  public void showsElapsedWhileWaitingForNativeProgress()
  {
    Context context = mock(Context.class);
    when(context.getString(R.string.ev_route_building)).thenReturn("Building driving route…");
    when(context.getString(R.string.ev_route_build_elapsed, "Building driving route…", "00:15"))
        .thenReturn("Building driving route… 00:15 elapsed");

    assertEquals("Building driving route… 00:15 elapsed", EvRoutePanel.formatBuildStatus(context, null, 0, "00:15"));
  }

  @Test
  public void showsNativeProgressWhileRebuildingWithStops()
  {
    Context context = mock(Context.class);
    when(context.getString(R.string.ev_route_adding, "Zunder, Wenea"))
        .thenReturn("Rebuilding route via Zunder, Wenea…");
    when(context.getString(R.string.ev_route_build_progress, "Rebuilding route via Zunder, Wenea…", 42, "00:35"))
        .thenReturn("Rebuilding route via Zunder, Wenea… 42% · 00:35 elapsed");

    assertEquals("Rebuilding route via Zunder, Wenea… 42% · 00:35 elapsed",
                 EvRoutePanel.formatBuildStatus(context, "Zunder, Wenea", 42, "00:35"));
  }
}
