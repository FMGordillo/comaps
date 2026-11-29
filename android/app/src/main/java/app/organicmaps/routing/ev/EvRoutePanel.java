package app.organicmaps.routing.ev;

import android.content.Context;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.TextView;
import app.organicmaps.R;
import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.downloader.MapManager;
import app.organicmaps.sdk.routing.RouteMarkData;
import app.organicmaps.sdk.routing.RouteMarkType;
import app.organicmaps.sdk.routing.RoutingController;
import app.organicmaps.sdk.util.concurrency.ThreadPool;
import app.organicmaps.sdk.util.concurrency.UiThread;
import app.organicmaps.settings.EvSettingsFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.json.JSONException;

public final class EvRoutePanel
{
  private final View mPanel;
  private final TextView mSummary;
  private final TextView mCharging;
  private final View mAddStops;
  private final View mSkipStop;
  private final TextView mBuildStatus;
  private final Runnable mRefreshBuildStatus = this::refreshBuildStatus;
  private final Set<EvChargingPlanner.Location> mSkipped = new HashSet<>();
  private EvChargingPlanner.Location mDestination;
  private volatile Request mRequest;
  private String mAddingStops;

  private record Request(int revision, EvEnergy.Settings settings, Set<String> preferredBrands,
                         Set<EvChargingPlanner.Location> skipped) {}

  public EvRoutePanel(View panel, TextView buildStatus)
  {
    mPanel = panel.findViewById(R.id.ev_route_charging_panel);
    mSummary = panel.findViewById(R.id.ev_route_summary);
    mCharging = panel.findViewById(R.id.ev_route_charging);
    mAddStops = panel.findViewById(R.id.ev_route_add_stops);
    mSkipStop = panel.findViewById(R.id.ev_route_skip_stop);
    mBuildStatus = buildStatus;
  }

  public boolean updateBuildStatus(boolean visible)
  {
    RoutingController routing = RoutingController.get();
    if (!routing.isBuilt())
      mRequest = null;
    if (!routing.isBuilding() || !routing.canUndoPlannedStops())
      mAddingStops = null;
    if (!routing.isPlanning())
      setDestination(null);
    else if (routing.isBuilding() && !mSkipped.isEmpty())
      updateDestination();
    boolean carPlanning = visible && routing.isPlanning() && routing.isVehicleRouterType();
    boolean building = carPlanning && routing.isBuilding();
    var missingMaps = carPlanning && !building ? routing.getMissingMaps() : List.<String>of();
    mBuildStatus.removeCallbacks(mRefreshBuildStatus);
    mBuildStatus.setVisibility(building || !missingMaps.isEmpty() ? View.VISIBLE : View.GONE);
    if (building)
    {
      refreshBuildStatus();
    }
    else if (!missingMaps.isEmpty())
    {
      var names = new ArrayList<String>(missingMaps.size());
      for (String id : missingMaps)
      {
        String name = MapManager.nativeGetName(id);
        names.add(TextUtils.isEmpty(name) ? id : name);
      }
      mBuildStatus.setText(
          mBuildStatus.getContext().getString(R.string.ev_route_missing_maps, String.join(", ", names)));
    }
    return building || !missingMaps.isEmpty();
  }

  private void refreshBuildStatus()
  {
    RoutingController routing = RoutingController.get();
    if (!routing.isBuilding() || mBuildStatus.getVisibility() != View.VISIBLE)
      return;

    String elapsed = DateUtils.formatElapsedTime(routing.getBuildElapsedSeconds());
    String text = formatBuildStatus(mBuildStatus.getContext(), mAddingStops, routing.getBuildProgress(), elapsed);
    if (!TextUtils.equals(text, mBuildStatus.getText()))
      mBuildStatus.setText(text);
    if (mBuildStatus.isAttachedToWindow())
      mBuildStatus.postDelayed(mRefreshBuildStatus, 5_000);
  }

  static String formatBuildStatus(Context context, String addingStops, int progress, String elapsed)
  {
    // shortcut: show the planned stops, not an active leg, until native progress reports the leg index.
    String stage = addingStops == null ? context.getString(R.string.ev_route_building)
                                       : context.getString(R.string.ev_route_adding, addingStops);
    return progress > 0 ? context.getString(R.string.ev_route_build_progress, stage, progress, elapsed)
                        : context.getString(R.string.ev_route_build_elapsed, stage, elapsed);
  }

  private void setDestination(EvChargingPlanner.Location destination)
  {
    if (Objects.equals(mDestination, destination))
      return;
    mDestination = destination;
    mSkipped.clear();
  }

  private void updateDestination()
  {
    var destination = RoutingController.get().getEndPoint();
    setDestination(destination == null ? null : new EvChargingPlanner.Location(destination.getLat(), destination.getLon()));
  }

  public void show(boolean carPlanning)
  {
    if (!carPlanning)
    {
      mRequest = null;
      mPanel.setVisibility(View.GONE);
      hideCharging();
      return;
    }

    Context context = mSummary.getContext();
    updateDestination();
    var request = new Request(RoutingController.get().getRouteGeometry().mRevision, EvSettingsFragment.read(context),
                              EvSettingsFragment.preferredBrands(context), Set.copyOf(mSkipped));
    if (request.equals(mRequest))
      return;

    hideCharging();
    double[] samples = Framework.nativeGetEvRouteSamples();
    if (samples == null)
    {
      mRequest = null;
      mPanel.setVisibility(View.GONE);
      return;
    }
    RouteMarkData[] marks = Framework.nativeGetRoutePoints();
    mRequest = request;
    mSummary.setText(R.string.ev_route_estimating);
    mPanel.setVisibility(View.VISIBLE);
    ThreadPool.getWorker().execute(() -> {
      if (request == mRequest)
        estimate(request, samples, marks);
    });
  }

  private void estimate(Request request, double[] samples, RouteMarkData[] marks)
  {
    List<EvRoute.Sample> points = EvRoute.decode(samples);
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
    boolean missedStop = missed;
    UiThread.run(() -> showEstimate(request, points, battery, added, missedStop));
  }

  private void showEstimate(Request request, List<EvRoute.Sample> points, EvRoute.Battery battery, List<String> added,
                            boolean missed)
  {
    if (!isCurrent(request))
      return;
    Context context = mSummary.getContext();
    String summary = context.getString(R.string.ev_route_summary, displayPercent(battery.arrival()),
                                       displayPercent(battery.lowest()), battery.lowestAtMeters() / 1000);
    if (!battery.meetsMinimums())
      summary += "\n" + context.getString(R.string.ev_charge_needed);
    mSummary.setText(summary);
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
    mSkipStop.setVisibility(View.GONE);
    mSkipStop.setOnClickListener(null);
  }

  private void planStops(Context context, List<EvRoute.Sample> points, Request request)
  {
    mCharging.setText(R.string.ev_route_finding_stops);
    mCharging.setVisibility(View.VISIBLE);
    ThreadPool.getWorker().execute(() -> {
      if (request != mRequest)
        return;
      List<EvChargingPlanner.Stop> stops = null;
      try
      {
        var stations = EvChargingStations.stations(context);
        if (request != mRequest)
          return;
        stops = EvChargingPlanner.plan(points, stations, request.settings(), request.preferredBrands(), request.skipped());
      }
      catch (IOException | JSONException ignored)
      {}
      List<EvChargingPlanner.Stop> result = stops;
      UiThread.run(() -> showStops(request, result));
    });
  }

  private boolean isCurrent(Request request)
  {
    RoutingController routing = RoutingController.get();
    return request == mRequest && routing.isPlanning() && routing.isVehicleRouterType() && routing.isBuilt()
        && routing.getRouteGeometry().mRevision == request.revision();
  }

  private void showStops(Request request, List<EvChargingPlanner.Stop> stops)
  {
    if (!isCurrent(request))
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
      if (!isCurrent(request))
        return;
      hideCharging();
      var names = new ArrayList<String>(marks.size());
      for (RouteMarkData mark : marks)
        names.add(mark.mTitle);
      mAddingStops = String.join(", ", names);
      if (RoutingController.get().addPlannedStops(marks))
        return;
      mAddingStops = null;
      mCharging.setText(R.string.ev_route_cannot_add_stops);
      mCharging.setVisibility(View.VISIBLE);
    });
    mAddStops.setVisibility(View.VISIBLE);
    mSkipStop.setOnClickListener(view -> new MaterialAlertDialogBuilder(context)
        .setTitle(R.string.ev_route_skip_title)
        .setItems(labels.toArray(CharSequence[]::new), (dialog, index) -> {
          if (!isCurrent(request))
            return;
          mSkipped.add(stops.get(index).candidate().station().location());
          show(true);
        })
        .setNegativeButton(android.R.string.cancel, null)
        .show());
    mSkipStop.setVisibility(View.VISIBLE);
  }

  private static int displayPercent(double percent)
  {
    return (int) Math.round(Math.max(0, percent));
  }
}
