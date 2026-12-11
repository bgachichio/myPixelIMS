package org.gachichio.pixelims.privileged;

import android.os.Bundle;

// Shizuku UserService, run as the shell uid. Exactly 3 methods of our own (build sheet M3),
// plus the destroy method Shizuku itself calls.
interface IPrivilegedService {
    void destroy() = 16777114;

    // Starts the broker for one validated request. Null when started, else the reason it was not.
    String startBroker(in Bundle args, IBinder watcher) = 1;

    // 1 registered, 0 not registered, -1 unknown. Active subIds only. Read-only.
    int readImsState(int subId) = 2;

    // One fixed command: settings put global adb_wifi_enabled 0. True when it exited 0.
    boolean debugOff() = 3;
}
