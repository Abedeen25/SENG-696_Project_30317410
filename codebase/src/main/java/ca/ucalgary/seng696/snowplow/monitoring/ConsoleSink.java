package ca.ucalgary.seng696.snowplow.monitoring;

/** Prints the activity stream to stdout (A1: console output is an in-scope interface). */
public final class ConsoleSink implements ActivitySink {

    private final boolean showTicks;
    private final boolean showPlatform;
    private final boolean showWeatherUpdates;

    /**
     * @param showTicks          print one line per clock tick
     * @param showPlatform       print DF/AMS traffic
     * @param showWeatherUpdates print the per-tick WeatherUpdate INFORMs (two per tick)
     */
    public ConsoleSink(boolean showTicks, boolean showPlatform, boolean showWeatherUpdates) {
        this.showTicks = showTicks;
        this.showPlatform = showPlatform;
        this.showWeatherUpdates = showWeatherUpdates;
    }

    @Override
    public void accept(ActivityEvent e) {
        if ((e.type() == ActivityType.TICK || e.type() == ActivityType.RECORD) && !showTicks) {
            return;
        }
        if (e.platform() && !showPlatform) {
            return;
        }
        if (!showWeatherUpdates && e.type() == ActivityType.MESSAGE && "INFORM".equals(e.performative())
                && "fipa-subscribe".equals(e.protocol())) {
            return;
        }
        String tick = e.tick() < 0 ? "   -" : String.format("%4d", e.tick());
        String line = switch (e.type()) {
            case MESSAGE -> String.format("[t%s] %-14s -> %-14s %-15s %-18s %s", tick, e.agent(), e.counterpart(),
                    e.performative(), e.protocol() == null ? "" : e.protocol(), e.summary());
            default -> String.format("[t%s] %-9s %-14s %s", tick, e.type(), e.agent(), e.summary());
        };
        System.out.println(line);
    }
}
