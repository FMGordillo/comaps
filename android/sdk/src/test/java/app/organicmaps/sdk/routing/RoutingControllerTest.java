package app.organicmaps.sdk.routing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import app.organicmaps.sdk.Framework;
import app.organicmaps.sdk.Router;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = {RoutingControllerTest.ShadowFramework.class, RoutingControllerTest.ShadowRouter.class})
public class RoutingControllerTest
{
  @Test
  public void backRestoresPreChargerWaypointsAndBuildsAgain()
  {
    RoutingController routing = new RoutingController();
    routing.prepare(null, null, Router.Vehicle);
    ReflectionHelpers.setField(routing, "mBuildState", RoutingController.BuildState.BUILT);
    RouteMarkData charger =
        new RouteMarkData("Charger", "CCS", RouteMarkType.Intermediate, 0, true, false, false, 40, -3);

    assertTrue(routing.addPlannedStops(List.of(charger)));
    assertTrue(routing.canUndoPlannedStops());
    assertEquals(1, ShadowFramework.builds);
    assertTrue(routing.cancelOrUndoPlannedStops());

    assertEquals(17, ShadowFramework.cancelledTransaction);
    assertEquals(2, ShadowFramework.builds);
    assertTrue(routing.isPlanning());
    assertFalse(routing.canUndoPlannedStops());
  }

  @Implements(Framework.class)
  public static class ShadowFramework
  {
    private static int builds;
    private static int cancelledTransaction;

    @Implementation
    protected static int nativeOpenRoutePointsTransaction()
    {
      return 17;
    }

    @Implementation
    protected static boolean nativeCouldAddIntermediatePoint()
    {
      return true;
    }

    @Implementation
    protected static RouteMarkData[] nativeGetRoutePoints()
    {
      return new RouteMarkData[0];
    }

    @Implementation
    protected static void nativeCancelRoutePointsTransaction(int id)
    {
      cancelledTransaction = id;
    }

    @Implementation
    protected static void nativeBuildRoute()
    {
      ++builds;
    }
  }

  @Implements(Router.class)
  public static class ShadowRouter
  {
    @Implementation
    protected static void nativeSet(int type)
    {}
  }
}
