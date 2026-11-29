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
      new EvChargingPlanner.Station(0, 2, "CCS East", "moeve", 120);
  private static final EvChargingPlanner.Station UNKNOWN =
      new EvChargingPlanner.Station(0, 3, "CCS West", "ionity", 0);

  @Test
  public void prefersKnownPowerAndReplansAfterSkipping()
  {
    var stops = EvChargingPlanner.plan(TRIP, List.of(KNOWN, UNKNOWN), R5, Set.of("ionity"), Set.of());
    assertEquals(KNOWN, stops.get(0).candidate().station());

    stops = EvChargingPlanner.plan(TRIP, List.of(KNOWN, UNKNOWN), R5, Set.of(), Set.of(KNOWN.location()));
    assertEquals(UNKNOWN, stops.get(0).candidate().station());
    assertEquals(1, stops.get(0).candidate().leg());
    assertTrue(stops.get(0).minutes() > 0);
  }

  @Test
  public void rejectsKnownSlowChargersEvenWhenPreferred()
  {
    var slow = new EvChargingPlanner.Station(0, 2, "Slow CCS", "slow", 22);
    assertTrue(EvChargingPlanner.plan(TRIP, List.of(slow), R5, Set.of("slow"), Set.of()).isEmpty());
    var stops = EvChargingPlanner.plan(TRIP, List.of(slow, UNKNOWN), R5, Set.of("slow"), Set.of());
    assertEquals(UNKNOWN, stops.get(0).candidate().station());
  }

  @Test
  public void prefersSelectedFastBrandAtComparablePosition()
  {
    var preferred = new EvChargingPlanner.Station(0, 2, "Preferred CCS", "ionity", 75);
    var stations = List.of(KNOWN, preferred);
    assertEquals(KNOWN, EvChargingPlanner.plan(TRIP, stations, R5, Set.of(), Set.of()).get(0).candidate().station());
    assertEquals(preferred,
                 EvChargingPlanner.plan(TRIP, stations, R5, Set.of("ionity"), Set.of()).get(0).candidate().station());
  }

  @Test
  public void excludesDistantAndUnreachableStops()
  {
    var distant = new EvChargingPlanner.Station(0.03, 2, "Off corridor", "", 100);
    var late = new EvChargingPlanner.Station(0, 4, "At arrival", "", 100);
    assertTrue(EvChargingPlanner.plan(TRIP, List.of(distant, late), R5, Set.of(), Set.of()).isEmpty());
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
