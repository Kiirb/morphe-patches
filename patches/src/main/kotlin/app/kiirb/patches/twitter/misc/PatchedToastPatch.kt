package app.kiirb.patches.twitter.misc

import app.kiirb.patches.twitter.shared.Constants.COMPATIBILITY_X
import app.kiirb.patches.twitter.shared.Constants.EXTENSION_PACKAGE
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch

private const val EXTENSION_CLASS = "$EXTENSION_PACKAGE/PatchedToast;"

/**
 * Pipeline smoke test: shows a toast when X starts, proving that
 * fingerprint matching, bytecode injection and the Java extension all work end to end.
 *
 * Replace or delete once your first real patch works.
 */
@Suppress("unused")
val patchedToastPatch = patch(
    name = "Show patched toast",
    description = "Shows a short toast when X starts, to confirm your custom patches were applied.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_X)

    extendWith("extensions/twitter.mpe")

    execute {
        val match = ApplicationOnCreateFingerprint.match()
        // Insert right after super.onCreate(), so the app context is ready.
        // p0 is "this" (the Application, which is a Context). The /range form works even when
        // p0 maps to a register above v15, which the plain invoke-static form cannot address.
        val index = match.instructionMatches.first().index + 1

        match.method.addInstructions(
            index,
            """
                invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->show(Landroid/content/Context;)V
            """,
        )
    }
}
