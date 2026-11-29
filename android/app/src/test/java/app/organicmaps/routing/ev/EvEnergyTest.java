package app.organicmaps.routing.ev;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EvEnergyTest
{
  private static final EvEnergy.Settings R5 = new EvEnergy.Settings(EvEnergy.Car.R5_52, 90, 10, 10, 80, 20, 100);

  @Test
  public void matchesPrototypeEnergyAtRoadSpeedAndOnDescents()
  {
    assertEquals(13.15939951, EvEnergy.segmentKwh(100_000, 0, 90, R5), 1e-8);
    assertEquals(19.34511801, EvEnergy.segmentKwh(100_000, 0, 120, R5), 1e-8);
    assertEquals(-0.20992488, EvEnergy.segmentKwh(1000, -100, 40, R5), 1e-8);
  }

  @Test
  public void matchesPrototypeColdAndCalibration()
  {
    var cold = new EvEnergy.Settings(EvEnergy.Car.R5_52, 90, 10, 10, 80, 0, 110);
    assertEquals(2.83277797, EvEnergy.segmentKwh(10_000, 200, 80, cold), 1e-8);
  }

  @Test
  public void matchesPrototypeChargingTaperAndUnknownPower()
  {
    assertEquals(23.92, EvEnergy.chargeMinutes(20, 80, 150, EvEnergy.Car.R5_52), 1e-8);
    assertEquals(50.51428571, EvEnergy.chargeMinutes(20, 90, 0, EvEnergy.Car.R5_40), 1e-8);
  }
}
