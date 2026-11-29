package app.organicmaps.routing.ev;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Set;
import org.junit.Test;

public class EvRouteTest
{
  @Test
  public void usesCumulativeDistanceAndTimeForTheBatteryEstimate()
  {
    var route = EvRoute.decode(new double[] {0, 0, 0, 0, 0, 0, 1, 100_000, 4000, 0, 0, 2, 200_000, 7000, 0});
    var settings = new EvEnergy.Settings(EvEnergy.Car.R5_52, 90, 10, 10, 80, 20, 100);
    var battery = EvRoute.estimate(route, settings, Set.of());
    assertEquals(27.49131, battery.arrival(), 1e-5);
    assertEquals(battery.arrival(), battery.lowest(), 0);
    assertEquals(200_000, battery.lowestAtMeters(), 0);
    assertTrue(battery.meetsMinimums());
  }

  @Test
  public void detectsArrivalMinimumAboveReserve()
  {
    var route = EvRoute.decode(new double[] {0, 0, 0, 0, 0, 0, 1, 100_000, 4000, 0});
    var settings = new EvEnergy.Settings(EvEnergy.Car.R5_52, 50, 10, 30, 80, 20, 100);
    assertFalse(EvRoute.estimate(route, settings, Set.of()).meetsMinimums());
  }
}
