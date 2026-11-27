# Reglas ProGuard para Gson y Eclipse Paho MQTT v3
-keep class com.panasonictv.remote.model.** { *; }
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**
