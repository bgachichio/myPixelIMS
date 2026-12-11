package android.app;

import android.content.ComponentName;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;

public interface IActivityManager extends IInterface {
    // Signature stable from Android 12 to 17 (Pixel IMS InstrumentationStarter.kt).
    boolean startInstrumentation(ComponentName className, String profileFile, int flags, Bundle arguments,
            IInstrumentationWatcher watcher, IUiAutomationConnection connection, int userId, String abiOverride);

    abstract class Stub {
        public static IActivityManager asInterface(IBinder obj) {
            throw new RuntimeException("stub");
        }
    }
}
