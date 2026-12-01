package com.google.android.accessibility.utils.widget;

import android.view.Window;
import android.view.WindowManager;

/** Helper functions related dialog settings. */
public class DialogUtils {

  /** Nika: the brightness of the dimmed screen, or -1 when the screen is not dimmed: the windows of menus keep it. */
  public static volatile float nikaDimBrightness = -1f;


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
