package ca.ucalgary.seng696.snowplow.domain;

/** How a scripted condition is detected: by the official feed (via Weather) or by a Plow sensor. */
public enum DetectionSource {
    OFFICIAL_FEED, PLOW_SENSOR
}
