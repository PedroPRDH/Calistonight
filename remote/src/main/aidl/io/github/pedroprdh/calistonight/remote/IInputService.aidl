// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.remote;

import android.view.KeyEvent;
import android.view.MotionEvent;

// Runs in a process that Shizuku starts with the permissions of the adb shell.
interface IInputService {
    // The number Shizuku reserves for stopping the service.
    void destroy() = 16777114;

    boolean canInject() = 1;
    oneway void injectKey(in KeyEvent event) = 2;
    oneway void injectMotion(in MotionEvent event) = 3;
    boolean createDevice(int id, in byte[] uhidCreate) = 4;
    oneway void sendReport(int id, in byte[] uhidInput) = 5;
    void destroyDevice(int id) = 6;
    // The size is reset if the process of "owner" dies.
    boolean setDisplaySize(IBinder owner, int width, int height) = 7;
    boolean resetDisplaySize() = 8;
}
