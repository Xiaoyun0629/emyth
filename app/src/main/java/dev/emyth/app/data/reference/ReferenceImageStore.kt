/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.reference

import android.content.Context
import java.io.File

/**
 * 生图参考图槽位管理（通用）。
 *
 * 参考图（三视图）按槽位名存到 filesDir/reference_images/{槽位名}/ 目录，
 * 供 edit_image 工具 / 生图界面读取，用来锁定形象。
 */
object ReferenceImageStore {
    data class Slot(val name: String, val images: List<String>)

    private fun slotsDir(context: Context): File =
        File(context.filesDir, "reference_images")

    fun listSlots(context: Context): List<Slot> {
        val root = slotsDir(context)
        if (!root.exists()) return emptyList()
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?.map { dir ->
                Slot(
                    name = dir.name,
                    images = dir.listFiles()
                        ?.filter { it.isFile }
                        ?.sortedBy { it.name }
                        ?.map { it.absolutePath }
                        ?: emptyList()
                )
            }
            ?: emptyList()
    }

    fun isValidSlotName(name: String): Boolean =
        name.isNotBlank() && !name.contains('/') && !name.contains("..")

    fun saveToSlot(context: Context, slotName: String, imagePaths: List<String>): Boolean {
        val name = slotName.trim()
        if (!isValidSlotName(name)) return false
        if (imagePaths.isEmpty()) return false
        val dir = File(slotsDir(context), name)
        dir.mkdirs()
        val ts = System.currentTimeMillis()
        var saved = false
        imagePaths.forEachIndexed { i, src ->
            runCatching {
                val srcFile = File(src)
                if (srcFile.exists()) {
                    val ext = srcFile.extension.ifBlank { "png" }
                    srcFile.copyTo(File(dir, "ref_${ts}_$i.$ext"), overwrite = true)
                    saved = true
                }
            }
        }
        return saved
    }

    fun slotImages(context: Context, slotName: String): List<String> {
        val dir = File(slotsDir(context), slotName)
        return dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.map { it.absolutePath } ?: emptyList()
    }

    fun deleteSlot(context: Context, slotName: String) {
        val dir = File(slotsDir(context), slotName)
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
    }
}
