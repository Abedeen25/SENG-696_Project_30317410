package ca.ucalgary.seng696.snowplow.domain;

/** Street-network node; WGS84 coordinates, longitude first (A2 &sect;10.4). */
public record Node(long nodeId, double longitude, double latitude) {
}
