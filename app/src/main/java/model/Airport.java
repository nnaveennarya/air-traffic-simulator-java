/**
 * Immutable airport location used by the simulation.
 */

package model;

/**
 * Class: Airport
 *   - All fields are final and there are no setters.
 *   - Thread-safe to publish and read without additional synchronization.
 * FIELDS :
 *   - id : unique integer identifier
 *   - x,y: coordinates (double precision for sub-cell accuracy)
 */

public final class Airport
{
    private final int id;
    private final double x, y;

    public Airport(int id, double x, double y)
    {
        this.id = id;
        this.x = x;
        this.y = y;
    }

    public int getId() { return id; }
    public double getX() { return x; }
    public double getY() { return y; }
}
