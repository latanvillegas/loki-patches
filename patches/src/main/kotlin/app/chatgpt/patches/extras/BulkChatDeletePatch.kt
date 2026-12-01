/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.chatgpt.patches.extras

import app.chatgpt.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.loki.patches.universal.menuFlagPatch
import app.loki.patches.universal.menuPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch

private val deleteConversationFingerprint = Fingerprint(
    strings = listOf("deleteConversation"),
    custom = match@{ method, _ ->
        method.parameterTypes.size == 3 && method.returnType == "Ljava/lang/Object;"
    },
)

private val archiveConversationFingerprint = Fingerprint(
    strings = listOf("archiveConversation"),
    custom = match@{ method, _ ->
        method.parameterTypes.size == 4 && method.returnType == "Ljava/lang/Object;"
    },
)

private val sidebarConversationFingerprint = Fingerprint(
    strings = listOf("SidebarConversation_"),
    custom = match@{ method, _ ->
        method.parameterTypes.size == 7 && method.returnType == "V"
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

    execute {
        val deleteMethod = deleteConversationFingerprint.method
        val archiveMethod = archiveConversationFingerprint.method
        val sidebarMethod = sidebarConversationFingerprint.method

        if (deleteMethod.implementation == null) {
            throw PatchException("Bulk Chat Delete: deleteConversation has no implementation")
        }
        if (archiveMethod.implementation == null) {
            throw PatchException("Bulk Chat Delete: archiveConversation has no implementation")
        }
        if (sidebarMethod.implementation == null) {
            throw PatchException("Bulk Chat Delete: SidebarConversation_ has no implementation")
        }
    }
}
