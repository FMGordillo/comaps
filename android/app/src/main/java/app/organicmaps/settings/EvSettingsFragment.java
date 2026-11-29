package app.organicmaps.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;
import androidx.annotation.Keep;
import androidx.preference.MultiSelectListPreference;
import androidx.preference.PreferenceManager;
import androidx.preference.SeekBarPreference;
import app.organicmaps.R;
import app.organicmaps.routing.ev.EvChargingStations;
import app.organicmaps.routing.ev.EvEnergy;
import app.organicmaps.sdk.util.concurrency.ThreadPool;
import app.organicmaps.sdk.util.concurrency.UiThread;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;

@Keep
public class EvSettingsFragment extends BaseXmlSettingsFragment
{
  private static final String PREFERRED_BRANDS = "ev_preferred_brands";

  @Override
  protected int getXmlResources()
  {
    return R.xml.prefs_ev;
  }

  @Override
  public void onCreatePreferences(Bundle state, String root)
  {
    super.onCreatePreferences(state, root);
    SeekBarPreference reserve = getPreference("ev_reserve");
    SeekBarPreference target = getPreference("ev_target");
    reserve.setOnPreferenceChangeListener((preference, value) -> validateTarget((int) value, target.getValue()));
    target.setOnPreferenceChangeListener((preference, value) -> validateTarget(reserve.getValue(), (int) value));
    MultiSelectListPreference brands = getPreference(PREFERRED_BRANDS);
    Context context = requireContext().getApplicationContext();
    ThreadPool.getWorker().execute(() -> {
      try
      {
        var entries = EvChargingStations.brands(context).entrySet().stream()
                          .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER)).toList();
        UiThread.run(() -> {
          if (!isAdded())
            return;
          brands.setEntries(entries.stream().map(Map.Entry::getValue).toArray(CharSequence[]::new));
          brands.setEntryValues(entries.stream().map(Map.Entry::getKey).toArray(CharSequence[]::new));
          brands.setEnabled(!entries.isEmpty());
        });
      }
      catch (IOException | JSONException ignored)
      {
        UiThread.run(() -> brands.setSummary(R.string.ev_route_chargers_unavailable));
      }
    });
  }

  private boolean validateTarget(int reserve, int target)
  {
    if (target > reserve)
      return true;
    Toast.makeText(requireContext(), R.string.ev_target_error, Toast.LENGTH_SHORT).show();
    return false;
  }

  public static EvEnergy.Settings read(Context context)
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
    EvEnergy.Car car = "40".equals(prefs.getString("ev_car", "52")) ? EvEnergy.Car.R5_40 : EvEnergy.Car.R5_52;
    return new EvEnergy.Settings(car, prefs.getInt("ev_departure", 90), prefs.getInt("ev_reserve", 10),
                                 prefs.getInt("ev_arrival", 10), prefs.getInt("ev_target", 80),
                                 prefs.getInt("ev_temperature", 20), prefs.getInt("ev_calibration", 100));
  }

  public static Set<String> preferredBrands(Context context)
  {
    return Set.copyOf(PreferenceManager.getDefaultSharedPreferences(context).getStringSet(PREFERRED_BRANDS, Set.of()));
  }
}
