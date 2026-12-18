package org.telegram.messenger;

import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

import org.telegram.ui.Cells.ChatMessageCell;

public final class JgGhostStyle {
    private static final float ALPHA = 0.7f;
    private static float opacity() {
        return org.telegram.ui.jerkgram.JgAppearance.enabled() ? 1f : ALPHA;
    }
    private static final long[] lastLog = new long[3];

    public static final class State {
        private boolean ghost;
    }

    public static void apply(View view, MessageObject message, State state) {
        boolean ghost = message != null && message.jgDeleted;
        if (ghost) {
            if (view.getLayerType() != View.LAYER_TYPE_NONE) {
                view.setLayerType(View.LAYER_TYPE_NONE, null);
            }
            if (view.getAlpha() != opacity()) {
                view.setAlpha(opacity());
            }
        } else if (state.ghost) {
            view.setLayerType(View.LAYER_TYPE_NONE, null);
            view.setAlpha(1f);
        }
        state.ghost = ghost;
    }

    public static void detach(View view, State state) {
        if (state.ghost) view.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    public static void trace(ChatMessageCell cell, Canvas canvas, int stage) {
        if (!JgLog.isVerboseEnabled()) return;
        MessageObject message = cell.getMessageObject();
        if (message == null || !message.jgDeleted) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastLog[stage] < 1000) {
            return;
        }
        lastLog[stage] = now;
        JgLog.force("JG alpha applied a" + message.currentAccount + " mid=" + message.getId()
                + " stage=" + (stage == 0 ? "bind" : stage == 1 ? "draw" : "manual")
                + " type=" + message.type + " layer=" + cell.getLayerType()
                + " alpha=" + cell.getAlpha() + " hardware=" + (canvas != null && canvas.isHardwareAccelerated()));
    }

    // ChatActivity bypasses View.draw during unclipped transitions. Its direct Canvas draw
    // does not consume the View alpha property, so this path gets one explicit layer.
    public static void drawManual(ChatMessageCell cell, Canvas canvas) {
        MessageObject message = cell.getMessageObject();
        if (message == null || !message.jgDeleted || opacity() == 1f) {
            cell.drawInternal(canvas);
            return;
        }
        trace(cell, canvas, 2);
        int save = canvas.saveLayerAlpha(0, 0, cell.getWidth(), cell.getHeight(), (int) (255 * opacity()));
        try {
            cell.drawInternal(canvas);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private JgGhostStyle() {
    }
}
