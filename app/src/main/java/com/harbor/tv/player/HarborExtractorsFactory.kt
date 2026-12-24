package com.harbor.tv.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser

@UnstableApi
class HarborExtractorsFactory(
    private val forceDolbyVisionBaseLayerProvider: (Format) -> Boolean,
) : ExtractorsFactory {

    private val delegate = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)

    override fun experimentalSetTextTrackTranscodingEnabled(
        textTrackTranscodingEnabled: Boolean,
    ): ExtractorsFactory {
        delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun setSubtitleParserFactory(
        subtitleParserFactory: SubtitleParser.Factory,
    ): ExtractorsFactory {
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(
        codecsToParseWithinGopSampleDependencies: Int,
    ): ExtractorsFactory {
        delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(
            codecsToParseWithinGopSampleDependencies,
        )
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        delegate.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    override fun createExtractors(): Array<Extractor> =
        delegate.createExtractors().map { wrap(it) }.toTypedArray()

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
    ): Array<Extractor> =
        delegate.createExtractors(uri, responseHeaders).map { wrap(it) }.toTypedArray()

    private fun wrap(extractor: Extractor): Extractor =
        SanitizingExtractor(extractor, forceDolbyVisionBaseLayerProvider)

    private class SanitizingExtractor(
        private val delegate: Extractor,
        private val forceDolbyVisionBaseLayerProvider: (Format) -> Boolean,
    ) : Extractor {

        override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

        override fun getSniffFailureDetails(): MutableList<SniffFailure> =
            delegate.getSniffFailureDetails()

        override fun init(output: ExtractorOutput) {
            delegate.init(
                object : ExtractorOutput {
                    override fun track(id: Int, type: Int): TrackOutput {
                        val base = output.track(id, type)
                        return if (type == C.TRACK_TYPE_VIDEO) {
                            SanitizingTrackOutput(base, forceDolbyVisionBaseLayerProvider)
                        } else {
                            base
                        }
                    }

                    override fun endTracks() = output.endTracks()

                    override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
                },
            )
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
            delegate.read(input, seekPosition)

        override fun seek(position: Long, timeUs: Long) = delegate.seek(position, timeUs)

        override fun release() = delegate.release()

        override fun getUnderlyingImplementation(): Extractor =
            delegate.getUnderlyingImplementation()
    }

    private class SanitizingTrackOutput(
        private val delegate: TrackOutput,
        private val forceDolbyVisionBaseLayerProvider: (Format) -> Boolean,
    ) : TrackOutput {

        override fun durationUs(durationUs: Long) = delegate.durationUs(durationUs)

        override fun format(format: Format) {
            val sanitized = VideoFormatSanitizer.sanitize(
                format = format,
                forceDolbyVisionBaseLayer = forceDolbyVisionBaseLayerProvider(format),
            )
            if (sanitized !== format) {
                Log.i(
                    TAG,
                    "Sanitized video format: ${format.sampleMimeType}/${format.codecs} -> ${sanitized.sampleMimeType}/${sanitized.codecs}",
                )
            }
            delegate.format(sanitized)
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean): Int =
            delegate.sampleData(input, length, allowEndOfInput)

        override fun sampleData(data: ParsableByteArray, length: Int) =
            delegate.sampleData(data, length)

        override fun sampleData(
            input: DataReader,
            length: Int,
            allowEndOfInput: Boolean,
            sampleDataPart: Int,
        ): Int = delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)

        override fun sampleData(
            data: ParsableByteArray,
            length: Int,
            sampleDataPart: Int,
        ) = delegate.sampleData(data, length, sampleDataPart)

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) = delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    private companion object {
        const val TAG = "HarborExtractors"
    }
}
