package app.organicmaps.routing.ev;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import org.json.JSONException;
import org.json.JSONObject;

public final class EvChargingStations
{
  private static Catalog sCatalog;

  private record Catalog(List<EvChargingPlanner.Station> stations, Map<String, String> brands) {}

  private EvChargingStations() {}

  public static Map<String, String> brands(Context context) throws IOException, JSONException
  {
    return load(context).brands();
  }

  static List<EvChargingPlanner.Station> stations(Context context) throws IOException, JSONException
  {
    return load(context).stations();
  }

  private static synchronized Catalog load(Context context) throws IOException, JSONException
  {
    if (sCatalog != null)
      return sCatalog;
    try (var input = new GZIPInputStream(context.getAssets().open("ev_chargers.json.gzip")))
    {
      var buffer = new ByteArrayOutputStream();
      byte[] bytes = new byte[8192];
      for (int count; (count = input.read(bytes)) != -1;)
        buffer.write(bytes, 0, count);
      var rows = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("stations");
      List<EvChargingPlanner.Station> stations = new ArrayList<>(rows.length());
      Map<String, String> brands = new TreeMap<>();
      for (int i = 0; i < rows.length(); ++i)
      {
        var row = rows.getJSONArray(i);
        String key = "";
        for (int column = 5; column >= 3 && key.isEmpty(); --column)
        {
          String label = row.isNull(column) ? "" : row.getString(column).trim();
          key = EvChargingPlanner.brandKey(label);
          if (!key.isEmpty())
            brands.putIfAbsent(key, label);
        }
        stations.add(new EvChargingPlanner.Station(row.getDouble(0), row.getDouble(1), row.getString(2), key,
                                                   row.optDouble(6, 0)));
      }
      sCatalog = new Catalog(List.copyOf(stations), Map.copyOf(brands));
      return sCatalog;
    }
  }
}
