/*
 * Copyright 2026 Nika contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.google.android.accessibility.talkback.nikafocus;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import com.google.android.accessibility.utils.NikaDiag;
import java.util.regex.Pattern;

/**
 * Nika 832: the power menu with a slider (OnePlus, OPPO, realme). The menu closes when a drag starts away from its
 * round button. So the swipe of the user is held back, and when the fingers are lifted Nika repeats it with two
 * fingers from the middle of the button. That swipe comes back to the touch code of Nika, which hands it to the
 * system as a drag, as TalkBack does. When the menu opens, the focus goes to the button.
 */
public final class NikaPowerMenu {
  private static final Pattern BUTTON =
      Pattern.compile("(?iu)(двум|двом|two)\\p{L}*\\s+(пальц|finger)");
  private static final Handler handler = new Handler(Looper.getMainLooper());

  private static boolean menuOpen = false;
  private static boolean touched = false;
  // While the swipe made by Nika runs, touches are not held back.
  private static boolean injecting = false;
  private static boolean holding = false;
  // 1 up, -1 down, 0 nothing to do.
  private static int direction = 0;

  private static final Runnable injectionOver = () -> injecting = false;

  private NikaPowerMenu() {}

  /** Follows the opening and the closing of the power menu. */
  public static void onEvent(AccessibilityService service, AccessibilityEvent event) {
    if (event == null) {
      return;
    }
    int type = event.getEventType();
    if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
      touched = true;
      return;
    }
    if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
      return;
    }
    CharSequence name = event.getClassName();
    boolean open = name != null && name.toString().contains("GlobalActions");
    if (open && !menuOpen) {
      touched = false;
      handler.postDelayed(() -> focusButton(service), 500);
      handler.postDelayed(() -> focusButton(service), 1100);
    }
    menuOpen = open;
  }

  private static void focusButton(AccessibilityService service) {
    try {
      if (!menuOpen || touched) {
        return;
      }
      AccessibilityNodeInfo button = findButton(service);
      if (button == null || button.isAccessibilityFocused()) {
        return;
      }
      boolean ok = button.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
      NikaDiag.log("touch", "nika832 power menu: the focus goes to the round button: " + ok);
    } catch (RuntimeException e) {
      NikaDiag.log("touch", "nika832 power menu: focus failed: " + e);
    }
  }

  private static AccessibilityNodeInfo findButton(AccessibilityService service) {
    return menuOpen ? find(service.getRootInActiveWindow(), 0) : null;
  }

  private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, int depth) {
    if (node == null || depth > 30) {
      return null;
    }
    CharSequence description = node.getContentDescription();
    if (description != null && BUTTON.matcher(description).find()) {
      return node;
    }
    for (int i = 0; i < node.getChildCount(); i++) {
      AccessibilityNodeInfo found = find(node.getChild(i), depth + 1);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  /** A new touch: nothing is held back yet. */
  public static void onTouchDown() {
    holding = false;
    direction = 0;
  }

  /**
   * Two fingers moved by dx, dy in a window of the system. Returns true if the touch is held back, because Nika
   * repeats it from the round button when the fingers are lifted.
   */
  public static boolean hold(AccessibilityService service, float dx, float dy) {
    if (injecting) {
      return false;
    }
    if (holding) {
      return true;
    }
    try {
      if (findButton(service) == null) {
        return false;
      }
    } catch (RuntimeException e) {
      return false;
    }
    holding = true;
    direction = Math.abs(dy) <= Math.abs(dx) ? 0 : (dy < 0 ? 1 : -1);
    return true;
  }

  /** The last finger is lifted: the held swipe is made from the round button. */
  public static void onTouchUp(AccessibilityService service) {
    if (!holding) {
      return;
    }
    final int dir = direction;
    holding = false;
    direction = 0;
    if (dir != 0) {
      // Android must first finish the touch of the user.
      handler.postDelayed(() -> swipe(service, dir), 250);
    }
  }

  private static void swipe(AccessibilityService service, int dir) {
    try {
      AccessibilityNodeInfo button = findButton(service);
      if (button == null) {
        NikaDiag.log("touch", "nika832 power menu: the round button is gone");
        return;
      }
      Rect r = new Rect();
      button.getBoundsInScreen(r);
      float height = service.getResources().getDisplayMetrics().heightPixels;
      // The start is a little behind the middle: the drag may begin only after the first part of the way.
      float from = r.exactCenterY() + dir * r.height() * 0.15f;
      float to = r.exactCenterY() - dir * height * 0.30f;
      to = Math.max(height * 0.05f, Math.min(height * 0.95f, to));
      float dx = Math.max(6f, r.width() * 0.15f);
      GestureDescription.Builder b = new GestureDescription.Builder();
      for (float x : new float[] {r.exactCenterX() - dx, r.exactCenterX() + dx}) {
        Path p = new Path();
        p.moveTo(x, from);
        p.lineTo(x, to);
        b.addStroke(new GestureDescription.StrokeDescription(p, 0, 600));
      }
      injecting = true;
      handler.removeCallbacks(injectionOver);
      handler.postDelayed(injectionOver, 2500);
      boolean sent =
          service.dispatchGesture(
              b.build(),
              new AccessibilityService.GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription g) {
                  NikaDiag.log("touch", "nika832 power menu: the swipe is done");
                  handler.postDelayed(injectionOver, 200);
                }

                @Override
                public void onCancelled(GestureDescription g) {
                  NikaDiag.log("touch", "nika832 power menu: the swipe was cancelled");
                  handler.postDelayed(injectionOver, 200);
                }
              },
              handler);
      if (!sent) {
        injecting = false;
      }
      NikaDiag.log(
          "touch",
          "nika832 power menu: two fingers " + (dir > 0 ? "up" : "down") + " from the round button " + r
              + ", " + (int) from + " to " + (int) to + ", sent " + sent);
    } catch (RuntimeException e) {
      injecting = false;
      NikaDiag.log("touch", "nika832 power menu: the swipe failed: " + e);
    }
  }
}
