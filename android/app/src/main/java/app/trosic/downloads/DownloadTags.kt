package app.trosic.downloads

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.File

/**
 * Writes the catalogue metadata into a finished audio file with jaudiotagger - the same
 * library the playback side already ships - so the plain files in `Music/Trosic` carry their
 * title, artist, album and cover into any other player, not just Trosic.
 *
 * Every failure is swallowed: a file that refuses tags is still a playable download, and
 * failing the whole download over an embedded picture would lose the listener the audio.
 */
internal object DownloadTags {

    fun apply(file: File, spec: DownloadSpec, coverBytes: ByteArray?) {
        runCatching {
            val audio = AudioFileIO.read(file)
            var tag = audio.tag
            if (tag == null) {
                // An MP3 with no ID3 header yet; jaudiotagger needs a tag object to write into.
                audio.createDefaultTag()
                tag = audio.tag
            }
            val target = tag ?: return@runCatching

            fun set(key: FieldKey, value: String?) {
                if (!value.isNullOrBlank()) {
                    runCatching { target.setField(key, value) }
                }
            }
            set(FieldKey.TITLE, spec.title)
            set(FieldKey.ARTIST, spec.artist)
            set(FieldKey.ALBUM, spec.album)
            set(FieldKey.ALBUM_ARTIST, spec.albumArtist)
            spec.trackNumber?.takeIf { it > 0 }?.let { set(FieldKey.TRACK, it.toString()) }
            set(FieldKey.YEAR, spec.year)

            val cover = coverBytes
            if (cover != null && cover.isNotEmpty()) {
                runCatching {
                    val coverFile = File(file.parentFile, "trosic-cover-${spec.trackId}.jpg")
                    try {
                        coverFile.writeBytes(cover)
                        val artwork = ArtworkFactory.createArtworkFromFile(coverFile)
                        target.setField(artwork)
                    } finally {
                        coverFile.delete()
                    }
                }
            }
            audio.commit()
        }
    }
}
