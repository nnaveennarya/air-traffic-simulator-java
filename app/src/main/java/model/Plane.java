/**
 * Mutable aircraft state shared between simulation workers and the UI.
 */

package model;

import edu.curtin.saed.assignment1.GridAreaIcon;

/**
 * Class: Plane
 * - x, y, state, currentAirportId are declared volatile to guarantee visibility
 *      across threads and atomic 64-bit reads/writes for doubles under the JMM.
 *  - icon is accessed from the JavaFX Application Thread (UI concerns). Any direct
 *      UI changes to the icon must be performed via Platform.runLater
*/
public final class Plane
{
    private final int id;
    private volatile double x, y;
    private volatile PlaneState state;
    private volatile int currentAirportId;
    private GridAreaIcon icon;

    public Plane(int id, int atAirportId, double x, double y)
    {
        this.id = id;
        this.currentAirportId = atAirportId;
        this.x = x;
        this.y = y;
        this.state = PlaneState.ON_GROUND;
    }

    public int getId() { return id; }
    public double getX() { return x; }
    public void setX(double x) { this.x = x; }
    public double getY() { return y; }
    public void setY(double y) { this.y = y; }
    public PlaneState getState() { return state; }
    public void setState(PlaneState state) { this.state = state; }
    public int getCurrentAirportId() { return currentAirportId; }
    public void setCurrentAirportId(int currentAirportId) { this.currentAirportId = currentAirportId; }
    public GridAreaIcon getIcon() { return icon; }
    public void setIcon(GridAreaIcon icon) { this.icon = icon; }
}
