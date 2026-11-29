package app.organicmaps.routing.ev;

public final class EvEnergy
{
  public enum Car
  {
    R5_52(52, 100, 1450),
    R5_40(40, 80, 1350);

    public final int capacityKwh;
    public final int maxChargeKw;
    final int massKg;

    Car(int capacityKwh, int maxChargeKw, int massKg)
    {
      this.capacityKwh = capacityKwh;
      this.maxChargeKw = maxChargeKw;
      this.massKg = massKg;
    }
  }

  public record Settings(Car car, int departure, int reserve, int arrival, int target, int temperature, int calibration)
  {}

  private EvEnergy() {}

  public static double segmentKwh(double meters, double climb, double kph, Settings settings)
  {
    if (meters == 0)
      return 0;
    double speed = kph / 3.6;
    double weight = (settings.car().massKg + 100) * 9.81;
    double work = (weight * 0.009 + 0.5 * 1.225 * 0.65 * speed * speed) * meters + weight * climb;
    double drive = work >= 0 ? work / 0.85 : work * 0.6;
    double auxiliary = 500 * meters / speed;
    double cold = Math.max(0, 20 - settings.temperature()) * 0.01;
    return (drive + auxiliary + (Math.max(0, drive) + auxiliary) * cold) / 3_600_000 * settings.calibration() / 100;
  }

  public static double chargeMinutes(double from, double to, double stationKw, Car car)
  {
    double kw = Math.min(car.maxChargeKw, stationKw > 0 ? stationKw : 50);
    return 60 * car.capacityKwh / 100.0 / kw
        * (Math.max(0, Math.min(to, 55) - from) + Math.max(0, Math.min(to, 80) - Math.max(from, 55)) / 0.6
           + Math.max(0, to - Math.max(from, 80)) / 0.35);
  }
}
