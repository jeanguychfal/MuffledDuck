# Test sounds

A 440 Hz tone, made once with FFmpeg 6.1 and committed: no network and no licence question. WAV files are written by the
tests themselves.

| File | Sound |
|---|---|
| `tone.mp3`, `tone.flac` | 1 s, 44.1 kHz, stereo: amplitude 0.5 on the left, 0.25 on the right |
| `tone.oga` | 0.1 s, 8 kHz, mono: FLAC inside Ogg, which the import refuses |
| `long.mp3`, `long.flac` | 8 s, 8 kHz, mono, amplitude 0.5: long enough to miss more than 0.5 s and still have 90% |

The tests cut the long ones to the first 93% and 70% of their bytes.

To make them again, in this folder:

```sh
T='aevalsrc=0.5*sin(2*PI*440*t)|0.25*sin(2*PI*440*t):s=44100:d=1'
L='aevalsrc=0.5*sin(2*PI*440*t):s=8000:d=8'
ffmpeg -y -f lavfi -i "$T" -c:a libmp3lame -b:a 64k -map_metadata -1 -bitexact tone.mp3
ffmpeg -y -f lavfi -i "$T" -c:a flac -sample_fmt s16 -metadata_header_padding 0 -map_metadata -1 -bitexact tone.flac
ffmpeg -y -f lavfi -i "$L" -c:a libmp3lame -b:a 16k -map_metadata -1 -bitexact long.mp3
ffmpeg -y -f lavfi -i "$L" -c:a flac -sample_fmt s16 -metadata_header_padding 0 -map_metadata -1 -bitexact long.flac
ffmpeg -y -f lavfi -i 'aevalsrc=0.5*sin(2*PI*440*t):s=8000:d=0.1' -c:a flac -sample_fmt s16 -map_metadata -1 -bitexact -f ogg tone.oga
```
