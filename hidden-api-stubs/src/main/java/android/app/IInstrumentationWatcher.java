package android.app;

import android.content.ComponentName;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;

public interface IInstrumentationWatcher extends IInterface {
    void instrumentationStatus(ComponentName name, int resultCode, Bundle results);

    void instrumentationFinished(ComponentName name, int resultCode, Bundle results);

    abstract class Stub extends Binder implements IInstrumentationWatcher {
        public static IInstrumentationWatcher asInterface(IBinder obj) {
            throw new RuntimeException("stub");
        }

        @Override
        public IBinder asBinder() {
            throw new RuntimeException("stub");
        }
    }
}
