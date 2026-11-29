package app.organicmaps.routing.ev;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.Test;

public class EvChargingPlannerTest
{
  private static final EvEnergy.Settings R5 = new EvEnergy.Settings(EvEnergy.Car.R5_52, 90, 10, 10, 80, 20, 100);
  private static final List<EvRoute.Sample> TRIP = List.of(new EvRoute.Sample(0, 0, 0, 0, 0),
                                                        new EvRoute.Sample(0, 1, 100_000, 4000, 0),
                                                        new EvRoute.Sample(0, 2, 200_000, 8000, 1),
                                                        new EvRoute.Sample(0, 3, 300_000, 12_000, 0),
                                                        new EvRoute.Sample(0, 4, 400_000, 16_000, 0));
  private static final EvChargingPlanner.Station KNOWN =
      new EvChargingPlanner.Station(0, 2, "CCS East", "Moevé", "", "", 120);
  private static final EvChargingPlanner.Station UNKNOWN =
      new EvChargingPlanner.Station(0, 3, "CCS West", "Ionity", "", "", 0);

  @Test
  public void prefersKnownPowerAndAppliesNetworkFilter()
  {
    var all = new EvChargingPlanner.Filter("any", "");
    var stops = EvChargingPlanner.plan(TRIP, List.of(KNOWN, UNKNOWN), R5, all);
    assertEquals(KNOWN, stops.get(0).candidate().station());

    var excluded = new EvChargingPlanner.Filter("exclude", "Moeve/Cepsa");
    stops = EvChargingPlanner.plan(TRIP, List.of(KNOWN, UNKNOWN), R5, excluded);
    assertEquals(UNKNOWN, stops.get(0).candidate().station());
    assertEquals(1, stops.get(0).candidate().leg());
    assertTrue(stops.get(0).minutes() > 0);
  }

  @Test
  public void excludesDistantAndUnreachableStops()
  {
    var distant = new EvChargingPlanner.Station(0.03, 2, "Off corridor", "", "", "", 100);
    var late = new EvChargingPlanner.Station(0, 4, "At arrival", "", "", "", 100);
    var all = new EvChargingPlanner.Filter("any", "");
    assertTrue(EvChargingPlanner.plan(TRIP, List.of(distant, late), R5, all).isEmpty());
    assertTrue(EvChargingPlanner.plan(TRIP, List.of(KNOWN), R5, new EvChargingPlanner.Filter("only", "")).isEmpty());
  }

  @Test
  public void recomputesBatteryAtConfirmedRoadWaypoints()
  {
    assertFalse(EvRoute.estimate(TRIP, R5, Set.of()).meetsMinimums());
    var withCharge = EvRoute.estimate(TRIP, R5, Set.of(2));
    assertTrue(withCharge.meetsMinimums());
    assertEquals(10, withCharge.arrival(), 1e-8);

    var tooLate = EvRoute.estimate(TRIP, R5, Set.of(4));
    assertFalse(tooLate.meetsMinimums());
  }
}
