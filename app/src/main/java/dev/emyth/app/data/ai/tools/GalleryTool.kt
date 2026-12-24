/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.tools

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import java.io.File

/**
 * 相册管理工具：列相册、翻相册图片、创建相册、把图片放进相册。
 */
fun createGalleryTool(context: Context): Tool = Tool(
    name = "album",
    description = "管理手机相册，机可以翻看和整理照片。action=list 列出所有相册；action=browse 翻看某相册的图片（分页，按时间倒序）；action=create 创建相册；action=add 把一张图片放进指定相册。",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                putJsonObject("action") {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("list"); add("browse"); add("create"); add("add")
                    })
                    put("description", "要执行的操作：list/browse/create/add")
                }
                putJsonObject("album") {
                    put("type", "string")
                    put("description", "相册名（browse/create/add 时需要）")
                }
                putJsonObject("image") {
                    put("type", "string")
                    put("description", "图片路径或 content:// URI（add 时需要，把这张图放进相册）")
                }
                putJsonObject("page") {
                    put("type", "integer")
                    put("description", "页码，从 0 开始（browse 时用）")
                }
                putJsonObject("page_size") {
                    put("type", "integer")
                    put("description", "每页数量，默认 20，最大 100（browse 时用）")
                }
            },
            required = listOf("action")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
        val album = params["album"]?.jsonPrimitive?.contentOrNull ?: ""
        val image = params["image"]?.jsonPrimitive?.contentOrNull ?: ""
        val page = params["page"]?.jsonPrimitive?.intOrNull ?: 0
        val pageSize = (params["page_size"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 100)

        try {
            when (action) {
                "list" -> listAlbums(context)
                "browse" -> browseAlbum(context, album, page, pageSize)
                "create" -> createAlbum(context, album)
                "add" -> addToAlbum(context, album, image)
                else -> listOf(UIMessagePart.Text(
                    buildJsonObject { put("success", false); put("error", "未知 action: $action（可选 list/browse/create/add）") }.toString()
                ))
            }
        } catch (e: Exception) {
            listOf(UIMessagePart.Text(
                buildJsonObject { put("success", false); put("error", e.message ?: "Unknown error") }.toString()
            ))
        }
    }
)

/** 列出所有相册（按 MediaStore 的 BUCKET 分组） */
private fun listAlbums(context: Context): List<UIMessagePart> {
    val projection = arrayOf(
        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Images.Media.BUCKET_ID,
        MediaStore.Images.Media.DATE_ADDED,
    )
    val albums = LinkedHashMap<String, MutableList<Long>>() // name -> dateAdded list（用于统计数量）
    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection, null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC"
    )?.use { cursor ->
        val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
        while (cursor.moveToNext()) {
            val name = cursor.getString(nameIdx) ?: "未知相册"
            val date = cursor.getLong(dateIdx)
            albums.getOrPut(name) { mutableListOf() }.add(date)
        }
    }

    val arr = buildJsonArray {
        albums.forEach { (name, dates) ->
            add(buildJsonObject {
                put("album", name)
                put("count", dates.size)
                put("latest_time", dates.firstOrNull() ?: 0L)
            })
        }
    }
    return listOf(UIMessagePart.Text(
        buildJsonObject {
            put("success", true)
            put("album_count", albums.size)
            put("albums", arr)
        }.toString()
    ))
}

/** 翻看某相册的图片（分页，按时间倒序） */
private fun browseAlbum(context: Context, album: String, page: Int, pageSize: Int): List<UIMessagePart> {
    if (album.isBlank()) {
        return listOf(UIMessagePart.Text(
            buildJsonObject { put("success", false); put("error", "browse 需要 album 相册名") }.toString()
        ))
    }
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.DATE_ADDED,
        MediaStore.Images.Media.SIZE,
    )
    val selection = "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?"
    val items = mutableListOf<SimpleItem>()
    var total = 0
    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection, selection, arrayOf(album), "${MediaStore.Images.Media.DATE_ADDED} DESC"
    )?.use { cursor ->
        total = cursor.count
        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
        val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
        val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
        val start = page * pageSize
        var idx = 0
        while (cursor.moveToNext()) {
            if (idx < start) { idx++; continue }
            if (idx >= start + pageSize) break
            val id = cursor.getLong(idIdx)
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            items.add(SimpleItem(
                uri = uri.toString(),
                name = cursor.getString(nameIdx) ?: "",
                date = cursor.getLong(dateIdx),
                size = cursor.getLong(sizeIdx),
            ))
            idx++
        }
    }

    val arr = buildJsonArray {
        items.forEach { it ->
            add(buildJsonObject {
                put("uri", it.uri)
                put("name", it.name)
                put("date_added", it.date)
                put("size", it.size)
            })
        }
    }
    return listOf(UIMessagePart.Text(
        buildJsonObject {
            put("success", true)
            put("album", album)
            put("total", total)
            put("page", page)
            put("page_size", pageSize)
            put("images", arr)
        }.toString()
    ))
}

/** 创建相册目录 */
private fun createAlbum(context: Context, album: String): List<UIMessagePart> {
    if (album.isBlank()) {
        return listOf(UIMessagePart.Text(
            buildJsonObject { put("success", false); put("error", "create 需要 album 相册名") }.toString()
        ))
    }
    // 安全：相册名只允许常规字符，避免路径穿越
    val safeName = album.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { return listOf(UIMessagePart.Text(
        buildJsonObject { put("success", false); put("error", "相册名不合法") }.toString()
    )) }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        // Q+：相册会随第一张图自动出现，这里返回友好提示
        return listOf(UIMessagePart.Text(
            buildJsonObject {
                put("success", true)
                put("album", safeName)
                put("note", "相册会在第一次 add 图片时自动创建，无需手动建")
            }.toString()
        ))
    } else {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), safeName)
        val ok = dir.mkdirs()
        return listOf(UIMessagePart.Text(
            buildJsonObject {
                put("success", ok || dir.exists())
                put("album", safeName)
                put("path", dir.absolutePath)
            }.toString()
        ))
    }
}

/** 把一张图片放进相册（复制到 Pictures/相册名/） */
private fun addToAlbum(context: Context, album: String, image: String): List<UIMessagePart> {
    if (album.isBlank()) {
        return listOf(UIMessagePart.Text(
            buildJsonObject { put("success", false); put("error", "add 需要 album 相册名") }.toString()
        ))
    }
    if (image.isBlank()) {
        return listOf(UIMessagePart.Text(
            buildJsonObject { put("success", false); put("error", "add 需要 image 图片路径或 URI") }.toString()
        ))
    }
    val safeName = album.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()

    // 解析源图 InputStream
    val srcUri: Uri = when {
        image.startsWith("content://") -> Uri.parse(image)
        image.startsWith("file://") -> Uri.parse(image)
        else -> Uri.fromFile(File(image))
    }
    val srcStream = runCatching {
        if (srcUri.scheme == "content" || srcUri.scheme == "file") {
            context.contentResolver.openInputStream(srcUri)
        } else {
            File(image).inputStream()
        }
    }.getOrNull()

    if (srcStream == null) {
        return listOf(UIMessagePart.Text(
            buildJsonObject { put("success", false); put("error", "无法打开图片：$image") }.toString()
        ))
    }

    srcStream.use { input ->
        // 生成目标文件名（用源文件名或时间戳）
        val baseName = image.substringAfterLast('/').substringAfterLast('\\').ifBlank { "img_${System.currentTimeMillis()}" }
        val mime = guessMime(baseName)
        val displayName = if (baseName.contains('.')) baseName else "$baseName.${mimeExt(mime)}"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$safeName")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return listOf(UIMessagePart.Text(
                    buildJsonObject { put("success", false); put("error", "MediaStore 插入失败") }.toString()
                ))
            try {
                context.contentResolver.openOutputStream(uri)?.use { out -> input.copyTo(out) }
                    ?: run {
                        context.contentResolver.delete(uri, null, null)
                        return listOf(UIMessagePart.Text(
                            buildJsonObject { put("success", false); put("error", "无法写入目标") }.toString()
                        ))
                    }
                context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                return listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("album", safeName)
                        put("uri", uri.toString())
                        put("note", "已放进相册 $safeName")
                    }.toString()
                ))
            } catch (e: Exception) {
                context.contentResolver.delete(uri, null, null)
                return listOf(UIMessagePart.Text(
                    buildJsonObject { put("success", false); put("error", e.message ?: "写入失败") }.toString()
                ))
            }
        } else {
            // Pre-Q：直接写文件
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), safeName).apply { mkdirs() }
            val dest = File(dir, displayName)
            dest.outputStream().use { out -> input.copyTo(out) }
            // 通知媒体扫描
            runCatching {
                android.media.MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), null, null)
            }
            return listOf(UIMessagePart.Text(
                buildJsonObject {
                    put("success", true)
                    put("album", safeName)
                    put("path", dest.absolutePath)
                }.toString()
            ))
        }
    }
}

private fun guessMime(name: String): String = when (name.substringAfterLast('.').lowercase()) {
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "bmp" -> "image/bmp"
    else -> "image/jpeg"
}

private fun mimeExt(mime: String): String = when (mime) {
    "image/png" -> "png"
    "image/gif" -> "gif"
    "image/webp" -> "webp"
    "image/bmp" -> "bmp"
    else -> "jpg"
}

private data class SimpleItem(
    val uri: String,
    val name: String,
    val date: Long,
    val size: Long,
)
