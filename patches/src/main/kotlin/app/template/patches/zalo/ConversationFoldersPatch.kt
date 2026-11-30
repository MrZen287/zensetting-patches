package app.template.patches.zalo

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val FOLDERS = "Lapp/template/extension/zalo/navigation/ConversationFolders;"

private object FoldersTabSetup : Fingerprint(
    definingClass = "Lcom/zing/zalo/ui/maintab/msg/MessagesView;",
    name = "v7",
    parameters = emptyList(),
    returnType = "V",
)

private object FoldersMenuSetup : Fingerprint(
    definingClass = "Lcom/zing/zalo/ui/chat/contextmenu/ConversationContextMenuView;",
    name = "W6",
    parameters = listOf("Lpup;"),
    returnType = "Lcom/zing/zalo/zdesign/component/popover/PopoverView;",
)

private object FoldersMenuClick : Fingerprint(
    definingClass = "Lcom/zing/zalo/ui/chat/contextmenu/ConversationContextMenuView;",
    name = "X6",
    parameters = emptyList(),
    returnType = "V",
)

private object FoldersAdapterUpdate : Fingerprint(
    definingClass = "Lgug;", name = "W", parameters = listOf("Ljava/util/List;"), returnType = "V",
)

@Suppress("unused")
val conversationFoldersPatch = bytecodePatch(
    name = "Tab hội thoại tùy chọn",
    description = "Thêm tối đa 8 tab hội thoại có màu riêng và số tin chưa đọc. Nhấn giữ hội thoại để chuyển tab, hoặc nhấn giữ tab để đổi tên và sắp xếp bằng kéo thả.",
    default = true,
) {
    compatibleWith(Compatibility(name = "Zalo", packageName = "com.zing.zalo",
        targets = listOf(AppTarget(version = "26.11.01"))))
    extendWith("extensions/extension.mpe")

    execute {
        attachNezumiSettings("attachConversationFolders")
        FoldersAdapterUpdate.matchAll(1..1).single().method.addInstructionsWithLabels(0, """
            invoke-static {p0, p1}, $FOLDERS->filterRows(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;
            move-result-object p1
        """.trimIndent())
        val row = mutableClassDefBy("Lcom/zing/zalo/ui/moduleview/message/NormalMsgModuleView;")
            .methods.single { it.name == "R" && it.parameterTypes == listOf("Lpup;", "Z") }
        row.addInstruction(0, "invoke-static/range {p0 .. p1}, $FOLDERS->bindFolderColor(Landroid/view/View;Ljava/lang/Object;)V")
        val tabs = FoldersTabSetup.matchAll(1..1).single().method
        val setup = checkNotNull(tabs.implementation).instructions.toList()
        val listener = setup.indices.single {
            (setup[it] as? ReferenceInstruction)?.reference?.toString()?.contains(
                "Lcom/zing/zalo/zdesign/component/tab/ZdsTabBar;->setOnItemLongClickListener(") == true
        }
        tabs.addInstruction(listener + 1, "invoke-static/range {p0 .. p0}, $FOLDERS->attachTabs(Ljava/lang/Object;)V")

        val nativeMove = mutableClassDefBy("Lcom/zing/zalo/ui/maintab/msg/TabMsgContextMenuView;")
            .methods.single { it.name == "e7" && it.parameterTypes == listOf("Ljava/util/ArrayList;") }
        nativeMove.addInstructionsWithLabels(0, """
            invoke-static {}, $FOLDERS->hideNativeMoveAction()Z
            move-result v0
            if-eqz v0, :native_move
            return-void
            :native_move
            nop
        """.trimIndent())
        val menu = FoldersMenuSetup.matchAll(1..1).single().method
        val instructions = checkNotNull(menu.implementation).instructions.toList()
        val listResult = instructions.indices.single {
            (instructions[it] as? ReferenceInstruction)?.reference?.toString()?.endsWith(
                "->Y6(Lpup;)Ljava/util/List;") == true
        } + 1
        val items = (instructions[listResult] as OneRegisterInstruction).registerA
        menu.addInstructionsWithLabels(listResult + 1, """
            invoke-static {v$items, p0, p1}, $FOLDERS->addMenuAction(Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;
            move-result-object v$items
        """.trimIndent())
        val click = FoldersMenuClick.matchAll(1..1).single().method
        click.addInstructionsWithLabels(0, """
            invoke-static {p0}, $FOLDERS->handleMenuAction(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :native
            return-void
            :native
            nop
        """.trimIndent())
    }
}