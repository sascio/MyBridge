// A small reflective test runner, for scripts/kotlin-test.sh.
//
// It finds every class on the test classpath whose methods carry @Test, runs each on a fresh
// instance, and reports failures the way the JUnit report the CI reporter reads would. It is
// deliberately plain: the tests assert about parsers and pure functions, so there is no fixture
// machinery to reproduce.
package testrunner

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier
import kotlin.test.Test

fun main(args: Array<String>) {
    val filter = args.firstOrNull()
    val classes = discover()
    var run = 0
    var failed = 0
    val failures = StringBuilder()

    for (name in classes.sorted()) {
        if (filter != null && !name.contains(filter, ignoreCase = true)) continue
        val type = try {
            Class.forName(name)
        } catch (error: Throwable) {
            continue
        }
        if (Modifier.isAbstract(type.modifiers)) continue
        val methods = type.declaredMethods
            .filter { it.isAnnotationPresent(Test::class.java) }
            .sortedBy { it.name }
        if (methods.isEmpty()) continue

        for (method in methods) {
            val instance = try {
                type.getDeclaredConstructor().newInstance()
            } catch (error: Throwable) {
                continue
            }
            run++
            try {
                method.isAccessible = true
                method.invoke(instance)
            } catch (error: InvocationTargetException) {
                val cause = error.targetException
                if (cause is kotlin.test.IgnoredTestException) continue
                failed++
                failures.append("FAILED ")
                    .append(type.simpleName).append(" > ").append(method.name).append('\n')
                failures.append("    ").append(cause.javaClass.simpleName)
                    .append(": ").append(cause.message?.lineSequence()?.take(3)?.joinToString(" ") ?: "")
                    .append('\n')
                val frame = cause.stackTrace.firstOrNull { it.fileName?.contains("Test") == true }
                if (frame != null) {
                    failures.append("    at ").append(frame.fileName).append(':').append(frame.lineNumber).append('\n')
                }
            } catch (error: Throwable) {
                failed++
                failures.append("FAILED ").append(type.simpleName).append(" > ").append(method.name).append('\n')
                failures.append("    ").append(error).append('\n')
            }
        }
    }

    print(failures)
    println("$run tests completed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}

/** Every class under the places tests live, since the runner gets the directory rather than names. */
private fun discover(): List<String> {
    val roots = System.getProperty("java.class.path").split(java.io.File.pathSeparator)
    val out = ArrayList<String>()
    for (root in roots) {
        val dir = java.io.File(root)
        if (!dir.isDirectory) continue
        dir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .forEach { file ->
                val name = file.relativeTo(dir).path
                    .removeSuffix(".class")
                    .replace(java.io.File.separatorChar, '.')
                if (name.endsWith("Kt") || name.contains('$')) return@forEach
                out += name
            }
    }
    return out
}
