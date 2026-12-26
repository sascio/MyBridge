# Compile stubs

Stand-ins for dependencies that cannot be fetched in this sandbox, used only by
`scripts/kotlin-compile.sh`.

The sandbox reaches pypi, npm and github. `jdk4py` supplies a Temurin runtime and
`kotlin-jupyter-kernel` supplies the whole Kotlin compiler, so Kotlin does compile here — but the
JVM builds of `kotlinx-coroutines` and `kotlinx-datetime` are on Maven Central, which is not
reachable, and the npm packages are the JavaScript ones.

These files declare just enough of those APIs for the compiler to resolve the Live TV sources, so
that its real diagnostics — a wrong type, a missed argument, a declaration whose closing brace went
missing — are what gets reported. They are outside every source set and are never built into the app.
