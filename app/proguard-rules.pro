# Ktor discovers server internals by name at runtime.
-keepnames class io.ktor.** { *; }
# Only used by Ktor's optional IntelliJ debugger detection on desktop JVMs.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
