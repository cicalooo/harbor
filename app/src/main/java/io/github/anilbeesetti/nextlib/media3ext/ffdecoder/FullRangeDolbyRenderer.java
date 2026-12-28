package io.github.anilbeesetti.nextlib.media3ext.ffdecoder;

import android.os.Handler;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DecoderAudioRenderer;
import com.harbor.tv.player.DolbyRangeControl;
import java.util.function.BooleanSupplier;

/**
 * Decodes Dolby Digital and Dolby Digital Plus with NextLib's FFmpeg, without the dynamic range compression stored in
 * the track. FFmpeg applies it unless told otherwise, and NextLib has no setting for it.
 *
 * <p>In NextLib's package because its decoder class is only visible there.
 */
@UnstableApi
public final class FullRangeDolbyRenderer extends DecoderAudioRenderer<FfmpegAudioDecoder> {

  private static final int BUFFERS = 16;
  private static final int INPUT_BUFFER_SIZE = 960 * 6;

  private final BooleanSupplier enabled;

  public FullRangeDolbyRenderer(
      Handler eventHandler,
      AudioRendererEventListener eventListener,
      AudioSink audioSink,
      BooleanSupplier enabled) {
    super(eventHandler, eventListener, audioSink);
    this.enabled = enabled;
  }

  public static boolean isDolbyDigital(@Nullable String mimeType) {
    return MimeTypes.AUDIO_AC3.equals(mimeType)
        || MimeTypes.AUDIO_E_AC3.equals(mimeType)
        || MimeTypes.AUDIO_E_AC3_JOC.equals(mimeType);
  }

  @Override
  public String getName() {
    return "FullRangeDolbyRenderer";
  }

  @Override
  protected @C.FormatSupport int supportsFormatInternal(Format format) {
    if (!enabled.getAsBoolean() || !isDolbyDigital(format.sampleMimeType) || !FfmpegLibrary.isAvailable()) {
      return C.FORMAT_UNSUPPORTED_TYPE;
    }
    if (format.cryptoType != C.CRYPTO_TYPE_NONE) {
      return C.FORMAT_UNSUPPORTED_DRM;
    }
    return sinkSupportsFormat(Util.getPcmFormat(C.ENCODING_PCM_16BIT, format.channelCount, format.sampleRate))
        ? C.FORMAT_HANDLED
        : C.FORMAT_UNSUPPORTED_SUBTYPE;
  }

  @Override
  protected FfmpegAudioDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
      throws FfmpegDecoderException {
    int inputBufferSize = format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : INPUT_BUFFER_SIZE;
    FfmpegAudioDecoder decoder =
        new FfmpegAudioDecoder(format, BUFFERS, BUFFERS, inputBufferSize, /* outputFloat= */ false);
    // Before the first packet, so no sound is ever decoded with the compression
    DolbyRangeControl.INSTANCE.turnOff(decoder);
    return decoder;
  }

  @Override
  protected Format getOutputFormat(FfmpegAudioDecoder decoder) {
    return Util.getPcmFormat(decoder.getEncoding(), decoder.getChannelCount(), decoder.getSampleRate());
  }
}
