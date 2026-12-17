package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Tiny non-modal message shown over a component for ~1.8 seconds. */
public final class Toast {
    private Toast() { }

    public static void show(Component c, String msg) {
        if (c == null || !c.isShowing()) return;
        Window w = SwingUtilities.getWindowAncestor(c);
        final JWindow t = new JWindow(w);
        JLabel l = new JLabel(msg);
        l.setOpaque(true);
        l.setBackground(new Color(45, 45, 48));
        l.setForeground(Color.WHITE);
        l.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        t.add(l);
        t.pack();
        Point p = c.getLocationOnScreen();
        t.setLocation(p.x + 12, Math.max(p.y, p.y + c.getHeight() - t.getHeight() - 12));
        t.setFocusableWindowState(false);
        t.setVisible(true);
        Timer tm = new Timer(1800, new java.awt.event.ActionListener() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { t.dispose(); }
        });
        tm.setRepeats(false);
        tm.start();
    }
}
