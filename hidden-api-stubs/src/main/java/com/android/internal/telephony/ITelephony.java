package com.android.internal.telephony;

import android.os.IBinder;
import android.os.IInterface;

public interface ITelephony extends IInterface {
    // Takes a slot index, not a subId (Pixel IMS Moder.kt).
    void resetIms(int slotIndex);

    abstract class Stub {
        public static ITelephony asInterface(IBinder obj) {
            throw new RuntimeException("stub");
        }
    }
}
