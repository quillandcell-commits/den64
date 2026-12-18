package com.quillandcell.den64.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/** Walks a folder the player granted (OpenDocumentTree) with plain DocumentsContract queries. */
object SafTree {
    data class Entry(val uri: Uri, val name: String, val relativePath: String, val size: Long)

    fun displayName(resolver: ContentResolver, tree: Uri): String {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return runCatching {
            resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "folder"
    }

    /** Every file under [tree] (depth-limited, hidden folders skipped). */
    fun files(resolver: ContentResolver, tree: Uri, maxDepth: Int = 6): Sequence<Entry> = sequence {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val queue = ArrayDeque<Triple<String, String, Int>>().apply { add(Triple(rootId, "", 0)) }
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        while (queue.isNotEmpty()) {
            val (dirId, prefix, depth) = queue.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
            val batch = mutableListOf<Entry>()
            runCatching {
                resolver.query(children, cols, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (name.startsWith(".")) continue
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < maxDepth) queue.add(Triple(id, "$prefix$name/", depth + 1))
                        } else {
                            batch += Entry(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, "$prefix$name",
                                if (c.isNull(3)) 0 else c.getLong(3))
                        }
                    }
                }
            }
            yieldAll(batch)
        }
    }
}
