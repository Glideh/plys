package fr.plys.mobile.ui

import android.content.pm.ActivityInfo

/**
 * The screen orientation the app asks for: the player follows the device, landscape included, while the other
 * screens stay upright for now. The layouts already adapt to their width, so opening landscape to them only
 * takes changing this.
 */
fun screenOrientation(playing: Boolean): Int =
    if (playing) ActivityInfo.SCREEN_ORIENTATION_FULL_USER else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
