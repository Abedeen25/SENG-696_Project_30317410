package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.CountDownLatch;

/**
 * Window around {@link MonitorPanel}. Closing it during a run stops the clock so the run ends
 * early with its outputs written; after the run it stays open for inspection.
 */
public final class MonitorFrame extends JFrame {

    private final MonitorPanel panel;
    private final CountDownLatch closed = new CountDownLatch(1);
    private volatile boolean finished;

    private MonitorFrame(RunContext ctx, MonitorPanel panel) {
        super(panel.title());
        this.panel = panel;
        setContentPane(panel);
        setIconImages(AgentAvatar.appIcons());
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (!finished) {
                    ctx.clock().stop();
                }
                closed.countDown();
            }
        });
        setSize(1400, 860);
        setLocationByPlatform(true);
    }

    /** Shows {@code panel} in a new window (requires a display). */
    public static MonitorFrame open(RunContext ctx, MonitorPanel panel) {
        MonitorFrame[] holder = new MonitorFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                holder[0] = new MonitorFrame(ctx, panel);
                holder[0].setVisible(true);
            });
        } catch (Exception e) {
            throw new IllegalStateException("cannot open monitor window", e);
        }
        return holder[0];
    }

    public void runFinished(String outcome) {
        finished = true;
        panel.runFinished(outcome);
        SwingUtilities.invokeLater(() -> {
            setTitle(getTitle() + " (finished)");
            panel.setStatusSuffix("  \u00b7  close the window to exit");
        });
    }

    public void awaitClosed() {
        try {
            closed.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
