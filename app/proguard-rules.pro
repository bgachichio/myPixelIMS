# The UserService is created by Shizuku by class name, with a Context constructor.
-keep class org.gachichio.pixelims.privileged.PrivilegedService { <init>(...); *; }
-keep class org.gachichio.pixelims.privileged.BrokerInstrumentation { *; }
-keep class org.gachichio.pixelims.privileged.IPrivilegedService* { *; }
# Hidden API stubs are compileOnly; the real classes live in the framework.
-dontwarn android.app.IActivityManager**
-dontwarn android.app.IInstrumentationWatcher**
-dontwarn android.app.IUiAutomationConnection**
-dontwarn android.app.UiAutomationConnection
-dontwarn android.os.ServiceManager
-dontwarn com.android.internal.telephony.ITelephony**
# The broker's result arrives through our subclass of the watcher stub, called only by the framework.
# A rule on the stub itself did nothing (it is not part of this APK); this keeps our subclass's methods.
-keep class * extends android.app.IInstrumentationWatcher$Stub { *; }
