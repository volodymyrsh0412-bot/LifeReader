package com.google.android.accessibility.utils.widget;

import android.view.Window;
import android.view.WindowManager;

/** Helper functions related dialog settings. */
public class DialogUtils {

  /** Nika: the brightness of the dimmed screen, or -1 when the screen is not dimmed: the windows of menus keep it. */
  public static volatile float nikaDimBrightness = -1f;

  /** Nika 843: the screen is hidden: a black window is over everything, also while its brightness is not low yet. */
  public static volatile boolean nikaCurtain = false;

  /**
   * Nika 843: while the screen is hidden a window of Nika must not be seen: the low brightness is not enough. The window is
   * almost transparent, not fully: a view with zero alpha is not visible to the screen reader. For a dialog that is created.
   */
  public static void nikaHide(Window window) {
    if (window != null && nikaDimBrightness >= 0f) {
      window.getDecorView().setAlpha(0.02f);
    }
  }

  public static void setWindowTypeToDialog(Window window) {
    window.setType(getDialogType());
    float nikaBrightness = nikaDimBrightness;
    if (nikaBrightness >= 0f) {
      WindowManager.LayoutParams nikaAttrs = window.getAttributes();
      nikaAttrs.screenBrightness = nikaBrightness;
      window.setAttributes(nikaAttrs);
    }
  }
  
  public static int getDialogType() {
    return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
  }
}
