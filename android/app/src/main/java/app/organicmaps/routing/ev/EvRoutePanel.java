package app.organicmaps.routing.ev;

import android.content.Context;
import android.view.View;
import android.widget.TextView;
import app.organicmaps.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.settings.EvSettingsFragment;

public final class EvRoutePanel
{
  private final TextView mSummary;

  public EvRoutePanel(View panel)
  {
    mSummary = panel.findViewById(R.id.ev_route_summary);
  }

  public void show(boolean carPlanning)
  {
    double[] samples = carPlanning ? Framework.nativeGetEvRouteSamples() : null;
    if (samples == null)
    {
      mSummary.setVisibility(View.GONE);
      return;
    }

    Context context = mSummary.getContext();
    EvRoute.Battery battery = EvRoute.estimate(EvRoute.decode(samples), EvSettingsFragment.read(context));
    String summary = context.getString(R.string.ev_route_summary, displayPercent(battery.arrival()),
                                       displayPercent(battery.lowest()), battery.lowestAtMeters() / 1000);
    if (!battery.meetsMinimums())
      summary += "\n" + context.getString(R.string.ev_charge_needed);
    mSummary.setText(summary);
    mSummary.setVisibility(View.VISIBLE);
  }

  private static int displayPercent(double percent)
  {
    return (int) Math.round(Math.max(0, percent));
  }
}
