package app.template.patches.zalo

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

@Suppress("unused")
val chatAvatarCometPatch = bytecodePatch(
    name = "Chat avatar comet",
    description = "Adds an optional animated border to message avatars, with colors in Pro Setting.",
    default = true,
) {
    compatibleWith(Compatibility(
        name = "Zalo",
        packageName = "com.zing.zalo",
        apkFileType = ApkFileType.APKM,
        targets = listOf(AppTarget(version = "26.11.01")),
    ))
    extendWith("extensions/extension.mpe")
    execute {
        val avatar = mutableClassDefBy("Lcom/zing/zalo/ui/widget/GroupAvatarView;")
        val draw = avatar.methods.single {
            it.name == "onDraw" && it.parameterTypes == listOf("Landroid/graphics/Canvas;")
        }
        val restore = draw.implementation!!.instructions.withIndex().single { (_, insn) ->
            (insn as? ReferenceInstruction)?.reference?.toString() ==
                "Landroid/graphics/Canvas;->restore()V"
        }.index
        draw.replaceInstruction(restore,
            "invoke-static {p0, p1}, Lapp/template/extension/zalo/ui/ChatAvatarComet;->restoreAndDraw(Landroid/view/View;Landroid/graphics/Canvas;)V")
        attachNezumiSettings("attachAvatarComet")
    }
}