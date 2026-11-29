package app.organicmaps.routing.ev;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class EvChargingPlanner
{
  private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]");
  private static final double METERS_PER_DEGREE = 111_195;
  private static final double CORRIDOR_METERS = 2000;

  record Station(double lat, double lon, String name, String operator, String network, String brand, double kw) {}
  record Candidate(Station station, int index, int leg) {}
  record Stop(Candidate candidate, double minutes) {}
  record Filter(String mode, String names)
  {
    boolean includes(Station station, List<String> networks)
    {
      if ("any".equals(mode) || ("exclude".equals(mode) && networks.isEmpty()))
        return true;
      boolean matches = List.of(station.operator(), station.network(), station.brand(), station.name()).stream()
          .map(EvChargingPlanner::networkKey)
          .anyMatch(field -> networks.stream().anyMatch(field::contains));
      return "only".equals(mode) == matches;
    }

    List<String> networks()
    {
      List<String> networks = new ArrayList<>();
      for (String name : names.split(","))
      {
        switch (networkKey(name))
        {
        case "" -> {}
        case "teslasupercharger" -> networks.addAll(List.of("tesla", "supercharger"));
        case "moevecepsa" -> networks.addAll(List.of("moeve", "cepsa"));
        default -> networks.add(networkKey(name));
        }
      }
      return networks;
    }
  }

  private EvChargingPlanner() {}

  private static String networkKey(String name)
  {
    return NON_ALPHANUMERIC.matcher(Normalizer.normalize(name, Normalizer.Form.NFD).toLowerCase(Locale.ROOT))
        .replaceAll("");
  }

  static List<Stop> plan(List<EvRoute.Sample> points, List<Station> stations, EvEnergy.Settings settings, Filter filter)
  {
    if (settings.departure() == 0 || settings.departure() < settings.reserve())
      return List.of();

    int last = points.size() - 1;
    var atPoint = new Candidate[points.size()];
    var networks = filter.networks();
    double south = 90, north = -90, west = 180, east = -180;
    for (EvRoute.Sample point : points)
    {
      south = Math.min(south, point.lat());
      north = Math.max(north, point.lat());
      west = Math.min(west, point.lon());
      east = Math.max(east, point.lon());
    }
    for (Station station : stations)
    {
      double latMargin = CORRIDOR_METERS / METERS_PER_DEGREE;
      double lonMargin = latMargin / Math.cos(Math.toRadians(station.lat()));
      if (station.lat() < south - latMargin || station.lat() > north + latMargin || station.lon() < west - lonMargin
          || station.lon() > east + lonMargin || !filter.includes(station, networks))
        continue;
      Candidate candidate = project(points, station);
      if (candidate != null && candidate.index() < last)
      {
        Candidate previous = atPoint[candidate.index()];
        if (previous == null || station.kw() > previous.station().kw())
          atPoint[candidate.index()] = candidate;
      }
    }

    var energy = new double[points.size()];
    var needed = new double[points.size()];
    needed[last] = settings.arrival();
    for (int i = last; i > 0; --i)
    {
      energy[i] = EvRoute.segmentPercent(points.get(i - 1), points.get(i), settings);
      needed[i - 1] = Math.max(settings.reserve(), energy[i] + needed[i]);
    }

    List<Stop> stops = new ArrayList<>();
    int start = 0;
    double soc = settings.departure();
    while (start < last)
    {
      List<Reachable> reachable = new ArrayList<>();
      if (stops.isEmpty() && atPoint[start] != null && soc < settings.target())
        reachable.add(new Reachable(atPoint[start], soc));
      for (int end = start + 1; end <= last; ++end)
      {
        soc = Math.min(100, soc - energy[end]);
        if (soc <= 0 || soc < (end == last ? settings.arrival() : settings.reserve()) - 1e-8)
          break;
        if (end == last)
          return stops;
        if (atPoint[end] != null && soc < settings.target())
          reachable.add(new Reachable(atPoint[end], soc));
      }
      Reachable best = pick(reachable, points, settings.car().maxChargeKw);
      if (best == null)
        break;
      start = best.candidate().index();
      soc = Math.min(settings.target(), needed[start]);
      if (soc <= best.soc())
        break;
      stops.add(new Stop(best.candidate(), EvEnergy.chargeMinutes(best.soc(), soc, best.candidate().station().kw(),
                                                                 settings.car())));
    }
    return List.of();
  }

  private record Reachable(Candidate candidate, double soc)
  {
    double kw()
    {
      return candidate.station().kw();
    }
  }

  private static Reachable pick(List<Reachable> reachable, List<EvRoute.Sample> points, int capKw)
  {
    double threshold = reachable.stream().anyMatch(candidate -> candidate.kw() >= 50) ? 50
                       : reachable.stream().anyMatch(candidate -> candidate.kw() > 0) ? Double.MIN_VALUE
                                                                                   : 0;
    Reachable best = null;
    double farthest = 0;
    for (int i = reachable.size() - 1; i >= 0; --i)
    {
      Reachable entry = reachable.get(i);
      if (entry.kw() < threshold)
        continue;
      double meters = points.get(entry.candidate().index()).meters();
      if (best == null)
      {
        best = entry;
        farthest = meters;
      }
      else if (farthest - meters > 25_000)
        break;
      else if (Math.min(entry.kw(), capKw) > Math.min(best.kw(), capKw))
        best = entry;
    }
    return best;
  }

  private static Candidate project(List<EvRoute.Sample> points, Station station)
  {
    double lonScale = METERS_PER_DEGREE * Math.cos(Math.toRadians(station.lat()));
    double closest = CORRIDOR_METERS;
    int leg = 0;
    Candidate candidate = null;
    for (int i = 1; i < points.size(); ++i)
    {
      EvRoute.Sample from = points.get(i - 1);
      EvRoute.Sample to = points.get(i);
      if (from.checkpoint() > 0)
        leg = from.checkpoint();
      double x = (from.lon() - station.lon()) * lonScale;
      double y = (from.lat() - station.lat()) * METERS_PER_DEGREE;
      double endX = (to.lon() - station.lon()) * lonScale;
      double endY = (to.lat() - station.lat()) * METERS_PER_DEGREE;
      if (Math.min(x, endX) > closest || Math.max(x, endX) < -closest || Math.min(y, endY) > closest
          || Math.max(y, endY) < -closest)
        continue;
      double dx = endX - x;
      double dy = endY - y;
      double squared = dx * dx + dy * dy;
      double t = squared == 0 ? 0 : Math.max(0, Math.min(1, -(x * dx + y * dy) / squared));
      double gap = Math.hypot(x + t * dx, y + t * dy);
      if (gap < closest)
      {
        closest = gap;
        candidate = new Candidate(station, t < 0.5 ? i - 1 : i, leg);
      }
    }
    return candidate;
  }
}
