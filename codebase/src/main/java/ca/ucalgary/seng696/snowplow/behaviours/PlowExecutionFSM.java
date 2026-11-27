package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.execution.PlowMachine;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.core.behaviours.FSMBehaviour;
import jade.core.behaviours.SimpleBehaviour;

/**
 * Plow execution state machine (A2 Figure 13) as a JADE {@link FSMBehaviour}: Idle, Refilling,
 * Driving (a package, or the recovery path back to the depot), Failed, plus a final Left state
 * for a Plow that leaves the fleet. Each state behaviour advances the {@link PlowMachine} with the
 * budget granted by the movement phase and moves the FSM to the state the machine is in; with
 * nothing left to spend it reports itself settled (so the clock may advance) and blocks until the
 * next phase wakes it.
 */
public class PlowExecutionFSM extends FSMBehaviour {

    public static final String IDLE = "Idle";
    public static final String REFILLING = "Refilling";
    public static final String DRIVING = "Driving";
    public static final String FAILED = "Failed";
    public static final String LEFT = "Left";

    private static final String[] STATES = {IDLE, REFILLING, DRIVING, FAILED, LEFT};

    private final PlowMachine machine;
    private final Runnable changed;
    private final Runnable settled;

    /**
     * @param changed called after the machine moved or changed state (publish position/state)
     * @param settled called when all granted budget has been spent
     */
    public PlowExecutionFSM(Agent plow, PlowMachine machine, Runnable changed, Runnable settled) {
        super(plow);
        this.machine = machine;
        this.changed = changed;
        this.settled = settled;
        registerFirstState(new State(IDLE), IDLE);
        registerState(new State(REFILLING), REFILLING);
        registerState(new State(DRIVING), DRIVING);
        registerState(new State(FAILED), FAILED); // not final: an operator repair returns it to Idle
        registerLastState(new State(LEFT), LEFT);
        for (String from : new String[]{IDLE, REFILLING, DRIVING, FAILED}) {
            for (int to = 0; to < STATES.length; to++) {
                if (!STATES[to].equals(from)) {
                    registerTransition(from, STATES[to], to, new String[]{STATES[to]});
                }
            }
        }
    }

    /** Restarts the current state after new budget or a new award. */
    public void wake() {
        Behaviour current = getCurrent();
        if (current != null) {
            current.restart();
        } else {
            restart();
        }
    }

    private static String stateOf(PlowStatus s) {
        return switch (s) {
            case IDLE -> IDLE;
            case REFILLING -> REFILLING;
            case DRIVING, RETURNING -> DRIVING;
            case FAILED -> FAILED;
            case LEFT -> LEFT;
        };
    }

    private static int code(String state) {
        for (int i = 0; i < STATES.length; i++) {
            if (STATES[i].equals(state)) {
                return i;
            }
        }
        throw new IllegalArgumentException(state);
    }

    private final class State extends SimpleBehaviour {
        private final String name;
        private int exit = -1;

        State(String name) {
            this.name = name;
        }

        @Override
        public void onStart() {
            exit = -1;
        }

        @Override
        public void action() {
            boolean moved = machine.step();
            if (moved) {
                changed.run();
            }
            String target = stateOf(machine.status());
            if (!target.equals(name)) {
                exit = code(target);
                return;
            }
            if (name.equals(LEFT)) {
                settled.run();
                exit = code(name); // final state: the FSM ends here
                return;
            }
            if (name.equals(FAILED)) {
                settled.run();
                block(); // frozen until an operator repair wakes it
                return;
            }
            if (!machine.pending()) {
                settled.run();
                block();
            }
        }

        @Override
        public boolean done() {
            return exit >= 0;
        }

        @Override
        public int onEnd() {
            return exit;
        }
    }
}
