package app.kiirb.patches.twitter.misc

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall

/**
 * Matches the app's `Application.onCreate()` without knowing the (obfuscated) class name:
 * a method named onCreate, in a class extending android.app.Application, that calls super.onCreate().
 *
 * Same approach Piko uses for its NewX init hook, so it survives X updates.
 */
internal object ApplicationOnCreateFingerprint : Fingerprint(
    name = "onCreate",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        methodCall(definingClass = "Landroid/app/Application;", name = "onCreate"),
    ),
    custom = { _, classDef ->
        classDef.superclass == "Landroid/app/Application;"
    },
)
