package app.organicmaps.routing.ev;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;
import androidx.preference.PreferenceManager;
import app.organicmaps.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.concurrency.ThreadPool;
import app.organicmaps.sdk.util.concurrency.UiThread;
import app.organicmaps.settings.EvSettingsFragment;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.zip.GZIPInputStream;
import org.json.JSONException;
import org.json.JSONObject;

public final class EvRoutePanel
{
  private final TextView mSummary;
  private final TextView mCharging;
  private final View mAddStops;
  private Request mRequest;
  private static List<EvChargingPlanner.Station> sStations;

  private record Request(int revision, EvEnergy.Settings settings, EvChargingPlanner.Filter filter) {}

  public EvRoutePanel(View panel)
  {
    mSummary = panel.findViewById(R.id.ev_route_summary);
    mCharging = panel.findViewById(R.id.ev_route_charging);
    mAddStops = panel.findViewById(R.id.ev_route_add_stops);
  }

  public void show(boolean carPlanning)
  {
    if (!carPlanning)
    {
      mRequest = null;
      mSummary.setVisibility(View.GONE);
      hideCharging();
      return;
    }

    Context context = mSummary.getContext();
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
    var request = new Request(RoutingController.get().getRouteGeometry().mRevision, EvSettingsFragment.read(context),
                              new EvChargingPlanner.Filter(prefs.getString("ev_network_mode", "any"),
                                                           prefs.getString("ev_network_names", "")));
    if (request.equals(mRequest))
      return;

    hideCharging();
    double[] samples = Framework.nativeGetEvRouteSamples();
    if (samples == null)
    {
      mRequest = null;
      mSummary.setVisibility(View.GONE);
      return;
    }
    mRequest = request;
    List<EvRoute.Sample> points = EvRoute.decode(samples);
    RouteMarkData[] marks = Framework.nativeGetRoutePoints();
    var chargingPoints = new HashSet<Integer>();
    List<String> added = new ArrayList<>();
    boolean missed = false;
    for (RouteMarkData mark : marks)
    {
      if (mark.mPointType != RouteMarkType.Intermediate || !"CCS".equals(mark.mSubtitle))
        continue;
      added.add(mark.mTitle);
      boolean visited = false;
      for (int i = 1; i < points.size(); ++i)
      {
        EvRoute.Sample point = points.get(i);
        if (point.checkpoint() != mark.mIntermediateIndex + 1)
          continue;
        double latMeters = (point.lat() - mark.mLat) * 111_195;
        double lonMeters = (point.lon() - mark.mLon) * 111_195 * Math.cos(Math.toRadians(mark.mLat));
        if (Math.hypot(latMeters, lonMeters) <= 50)
        {
          chargingPoints.add(i);
          visited = true;
        }
        break;
      }
      missed |= !visited;
    }
    EvRoute.Battery battery = EvRoute.estimate(points, request.settings(), chargingPoints);
    String summary = context.getString(R.string.ev_route_summary, displayPercent(battery.arrival()),
                                       displayPercent(battery.lowest()), battery.lowestAtMeters() / 1000);
    if (!battery.meetsMinimums())
      summary += "\n" + context.getString(R.string.ev_charge_needed);
    mSummary.setText(summary);
    mSummary.setVisibility(View.VISIBLE);
    if (!added.isEmpty())
    {
      mCharging.setText(context.getString(R.string.ev_route_added_stops, String.join(", ", added)) + "\n"
                        + context.getString(missed ? R.string.ev_route_missed_stop : R.string.ev_route_check_stops));
      mCharging.setVisibility(View.VISIBLE);
    }
    else if (!battery.meetsMinimums())
      planStops(context.getApplicationContext(), points, request);
  }

  private void hideCharging()
  {
    mCharging.setVisibility(View.GONE);
    mAddStops.setVisibility(View.GONE);
    mAddStops.setOnClickListener(null);
  }

  private void planStops(Context context, List<EvRoute.Sample> points, Request request)
  {
    mCharging.setText(R.string.ev_route_finding_stops);
    mCharging.setVisibility(View.VISIBLE);
    ThreadPool.getWorker().execute(() -> {
      List<EvChargingPlanner.Stop> stops = null;
      try
      {
        stops = EvChargingPlanner.plan(points, loadStations(context), request.settings(), request.filter());
      }
      catch (IOException | JSONException ignored)
      {}
      List<EvChargingPlanner.Stop> result = stops;
      UiThread.run(() -> showStops(request, result));
    });
  }

  private void showStops(Request request, List<EvChargingPlanner.Stop> stops)
  {
    RoutingController routing = RoutingController.get();
    if (request != mRequest || !routing.isPlanning() || !routing.isBuilt()
        || routing.getRouteGeometry().mRevision != request.revision())
      return;
    if (stops == null || stops.isEmpty())
    {
      mCharging.setText(stops == null ? R.string.ev_route_chargers_unavailable : R.string.ev_route_no_stops);
      return;
    }
    Context context = mCharging.getContext();
    List<RouteMarkData> marks = new ArrayList<>(stops.size());
    List<String> labels = new ArrayList<>(stops.size());
    for (EvChargingPlanner.Stop stop : stops)
    {
      var candidate = stop.candidate();
      var station = candidate.station();
      labels.add(station.kw() > 0
                     ? context.getString(R.string.ev_route_stop, station.name(), Math.round(station.kw()),
                                         Math.round(stop.minutes()))
                     : context.getString(R.string.ev_route_stop_unknown, station.name(), Math.round(stop.minutes())));
      marks.add(new RouteMarkData(station.name(), "CCS", RouteMarkType.Intermediate, candidate.leg() + marks.size(),
                                  true, false, false, station.lat(), station.lon()));
    }
    mCharging.setText(context.getString(R.string.ev_route_proposed_stops, String.join("\n", labels)));
    mAddStops.setOnClickListener(view -> {
      if (request == mRequest && routing.getRouteGeometry().mRevision == request.revision())
      {
        if (!routing.addPlannedStops(marks))
          mCharging.setText(R.string.ev_route_cannot_add_stops);
        view.setVisibility(View.GONE);
      }
    });
    mAddStops.setVisibility(View.VISIBLE);
  }

  private static synchronized List<EvChargingPlanner.Station> loadStations(Context context)
      throws IOException, JSONException
  {
    if (sStations != null)
      return sStations;
    try (var input = new GZIPInputStream(context.getAssets().open("ev_chargers.json.gzip")))
    {
      var buffer = new ByteArrayOutputStream();
      byte[] bytes = new byte[8192];
      for (int count; (count = input.read(bytes)) != -1;)
        buffer.write(bytes, 0, count);
      var rows = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("stations");
      List<EvChargingPlanner.Station> stations = new ArrayList<>(rows.length());
      for (int i = 0; i < rows.length(); ++i)
      {
        var row = rows.getJSONArray(i);
        stations.add(new EvChargingPlanner.Station(row.getDouble(0), row.getDouble(1), row.getString(2),
                                                   row.isNull(3) ? "" : row.getString(3),
                                                   row.isNull(4) ? "" : row.getString(4),
                                                   row.isNull(5) ? "" : row.getString(5), row.optDouble(6, 0)));
      }
      sStations = stations;
      return sStations;
    }
  }

  private static int displayPercent(double percent)
  {
    return (int) Math.round(Math.max(0, percent));
  }
}
