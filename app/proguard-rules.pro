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
# The broker's result arrives through BrokerWatcher, called only by the framework's Stub.onTransact.
# Kept by name: R8 cannot resolve the hidden superclass, so an "extends" rule matches nothing.
-keep class org.gachichio.pixelims.privileged.BrokerWatcher { *; }
