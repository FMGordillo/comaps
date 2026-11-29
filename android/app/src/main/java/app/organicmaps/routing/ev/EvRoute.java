package app.organicmaps.routing.ev;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class EvRoute
{
  public record Sample(double lat, double lon, double meters, double seconds, int checkpoint) {}

  public record Battery(double arrival, double lowest, double lowestAtMeters, boolean meetsMinimums) {}

  private EvRoute() {}

  public static List<Sample> decode(double[] samples)
  {
    List<Sample> points = new ArrayList<>(samples.length / 5);
    for (int i = 0; i < samples.length; i += 5)
      points.add(new Sample(samples[i], samples[i + 1], samples[i + 2], samples[i + 3], (int) samples[i + 4]));
    return points;
  }

  static double segmentPercent(Sample from, Sample to, EvEnergy.Settings settings)
  {
    double meters = to.meters() - from.meters();
    double seconds = to.seconds() - from.seconds();
    double speed = seconds > 0 ? Math.max(5, meters * 3.6 / seconds) : 30;
    // shortcut: car routing does not load elevation, use grade when offline altitude samples are available.
    return EvEnergy.segmentKwh(meters, 0, speed, settings) * 100 / settings.car().capacityKwh;
  }

  public static Battery estimate(List<Sample> points, EvEnergy.Settings settings, Set<Integer> chargingPoints)
  {
    double soc = settings.departure();
    double lowest = soc;
    double lowestAt = 0;
    boolean feasible = soc > 0 && soc >= settings.reserve();
    for (int i = 1; i < points.size(); ++i)
    {
      Sample point = points.get(i);
      soc = Math.min(100, soc - segmentPercent(points.get(i - 1), point, settings));
      if (soc < lowest)
      {
        lowest = soc;
        lowestAt = point.meters();
      }
      double minimum = i == points.size() - 1 ? settings.arrival() : settings.reserve();
      boolean reachable = soc > 0 && soc >= minimum - 1e-8;
      feasible &= reachable;
      if (reachable && chargingPoints.contains(i))
        soc = Math.max(soc, Math.min(settings.target(), neededFrom(points, settings, i, chargingPoints)));
    }
    return new Battery(soc, lowest, lowestAt, feasible);
  }

  private static double neededFrom(List<Sample> points, EvEnergy.Settings settings, int from, Set<Integer> stops)
  {
    int to = from + 1;
    while (to < points.size() - 1 && !stops.contains(to))
      ++to;
    double needed = to == points.size() - 1 ? settings.arrival() : settings.target();
    for (int i = to; i > from; --i)
      needed = Math.max(settings.reserve(), needed + segmentPercent(points.get(i - 1), points.get(i), settings));
    return needed;
  }
}
