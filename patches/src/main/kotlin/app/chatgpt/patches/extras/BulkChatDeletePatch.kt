/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.chatgpt.patches.extras

import app.chatgpt.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.loki.patches.universal.menuFlagPatch
import app.loki.patches.universal.menuPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import org.w3c.dom.Element

private const val REMOVE_FROM_PROJECT = 0x7f130c9dL
private const val ARCHIVE_CHAT = 0x7f130c44L
private const val FIND_IN_CHAT = 0x7f130bbfL

private val bulkSelectLabel = resourcePatch {
    execute {
        document("res/values/strings.xml").use { document ->
            val root = document.documentElement
            for (i in 0 until root.childNodes.length) {
                val node = root.childNodes.item(i)
                if (node is Element && node.getAttribute("name") == "loki_bulk_select") return@use
            }
            root.appendChild(document.createElement("string").apply {
                setAttribute("name", "loki_bulk_select")
                textContent = "Select"
            })
        }
    }
}

private val historyContextMenuBuilderFingerprint = Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    custom = match@{ method, classDef ->
        if (classDef.type != "Lkjd0;" || method.name != "invoke") return@match false
        val literals = method.implementation?.instructions
            ?.mapNotNull { (it as? WideLiteralInstruction)?.wideLiteral }?.toSet() ?: return@match false
        REMOVE_FROM_PROJECT in literals && ARCHIVE_CHAT in literals && FIND_IN_CHAT !in literals
    },
)

private val historySidebarItemFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    custom = match@{ method, classDef ->
        classDef.type == "Ljzc;" &&
            method.name == "l" &&
            method.parameterTypes.size == 14 &&
            method.parameterTypes[0].toString() == "Lsjd0;"
    },
)

private val historyViewModelInitFingerprint = Fingerprint(
    custom = match@{ method, classDef ->
        classDef.type == "Ly6v;" &&
            method.name == "<init>" &&
            method.parameterTypes.size == 14 &&
            classDef.methods.any { m -> m.name == "R" && m.parameterTypes.size == 3 && m.returnType == "Ljava/lang/Object;" } &&
            classDef.methods.any { m -> m.name == "M" && m.parameterTypes.size == 3 && m.returnType == "Ljava/lang/Object;" }
    },
)

@Suppress("unused")
val bulkChatDeletePatch = bytecodePatch(
    name = "Eliminar chats en lote",
    description = "Permite seleccionar y eliminar o archivar múltiples conversaciones desde la barra lateral.",
    default = false,
) {
    category("Declutter")
    compatibleWith(COMPATIBILITY_CHATGPT)
    dependsOn(menuFlagPatch("app.loki.menu.bulkdelete"))
    dependsOn(menuPatch)
    dependsOn(settingsRowPatch)
    dependsOn(bulkSelectLabel)

    execute {
        val menuMethod = historyContextMenuBuilderFingerprint.method
        if (menuMethod.implementation == null) {
            throw PatchException("Bulk Chat Delete: HistoryContextMenu builder has no implementation")
        }

        val sidebarItemMethod = historySidebarItemFingerprint.method
        if (sidebarItemMethod.implementation == null) {
            throw PatchException("Bulk Chat Delete: HistorySidebarItem has no implementation")
        }

        val vmInitMethod = historyViewModelInitFingerprint.method
        val vmInsns = vmInitMethod.implementation?.instructions
            ?: throw PatchException("Bulk Chat Delete: HistoryViewModel.<init> has no implementation")
        val returnIndex = vmInsns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
        if (returnIndex < 0) {
            throw PatchException("Bulk Chat Delete: HistoryViewModel.<init> missing return-void")
        }

        menuMethod.addInstructions(
            0,
            "invoke-static/range {p0 .. p1}, Lapp/loki/extension/BulkChatDelete;->menu(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
        sidebarItemMethod.addInstructions(
            0,
            "invoke-static/range {p0 .. p0}, Lapp/loki/extension/BulkChatDelete;->observeSidebarItem(Ljava/lang/Object;)V",
        )
        vmInitMethod.addInstructions(
            returnIndex,
            "invoke-static/range {p0 .. p0}, Lapp/loki/extension/BulkChatDelete;->setViewModel(Ljava/lang/Object;)V",
        )
    }
}
