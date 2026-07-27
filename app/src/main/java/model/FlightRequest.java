/**
 * Immutable request to dispatch a plane between two airports.
 */

package model;

/** Class: FlightRequest
 * Simple immutable flight request from origin to destination airport.
 * Fields are final, no setters; instances are thread-safe to share.
 * origin : airport ID where the flight starts
 * dest   : airport ID where the flight should land*/

public final class FlightRequest
{
    private final int origin;
    private final int dest;

    public FlightRequest(int origin, int dest)
    {
        this.origin = origin;
        this.dest = dest;
    }

    public int origin() { return origin; }
    public int dest()   { return dest; }
}
