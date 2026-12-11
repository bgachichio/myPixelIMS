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
-keep class android.app.IInstrumentationWatcher$Stub { *; }
