# Keep public API surface of the :adult-mode feature module intact for reflection/serialization safety.
-keep class com.kazistube.adultmode.security.** { *; }
-keep class com.kazistube.adultmode.data.** { *; }
