package com.breadandbayonets.ui;

import com.breadandbayonets.ai.AiPlayer;
import com.breadandbayonets.core.Order;
import com.breadandbayonets.core.Views;

import java.util.List;

/**
 * The one coupling point between this Swing shell and an automated opponent.
 *
 * <p>An opponent is given <b>only its own side's information view</b>
 * ({@code game.viewFor(side)}): its own columns and magazines, enemy columns
 * only as ageing scouting reports, plus the static network inside the view. It
 * never sees the omniscient view, the {@code Game} object or the full state, so
 * hidden information stays hidden however the AI is written, and toggling the
 * debug view on screen changes nothing for it.
 *
 * <p>{@code GamePanel} asks for orders at the start of each 2-day turn and again
 * after a half-day in which contact led to battle — the same rhythm the headless
 * driver in {@code tools} uses, and the same moments the human gets fresh orders.
 * Swapping in another AI means writing one more factory here; no other UI code
 * knows the AI package exists.
 */
interface Opponent {
    /** Short label for the opponent selector. */
    String name();

    /**
     * Orders for the side whose view this is. May be empty: orders already
     * given persist in the engine until replaced or the destination is reached.
     */
    List<Order> ordersFor(Views.SideView ownView);

    /** No opponent: the other side gets no new orders (existing orders persist). */
    static Opponent none() {
        return new Opponent() {
            public String name() { return "None"; }
            public List<Order> ordersFor(Views.SideView ownView) { return List.of(); }
        };
    }

    /**
     * The v1 AI ({@code com.breadandbayonets.ai.AiPlayer}), which is stateless and
     * deterministic, so an instance is made per request for whichever side the
     * view belongs to. {@code AiPlayer} itself refuses a view of the other side.
     */
    static Opponent ai() {
        return new Opponent() {
            public String name() { return "AI"; }
            public List<Order> ordersFor(Views.SideView ownView) {
                return new AiPlayer(ownView.side()).orders(ownView);
            }
        };
    }
}
