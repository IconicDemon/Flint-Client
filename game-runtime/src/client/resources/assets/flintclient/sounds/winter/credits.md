# Winter title-screen music: credits and licences

All five tracks are real recorded performances (no MIDI, no synthesiser renders) of the composers' own scores, with no later arrangements. Every composition is in the public domain, and every recording is in the public domain: four were released into the public domain by Musopen, and one by its performer through Musopen. No track is CC-BY-NC, ND or SA, so no licence requires attribution. Musopen asks for in-line attribution, and we credit every performer anyway.

Suggested in-client credit line:
> Music: Haydn "Lark" Quartet, II, Musopen String Quartet. Chopin Nocturne Op. 9 No. 2, Frank Lévy / Musopen. Gymnopédie No. 1, Robin Alciatore / Musopen. Borodin Notturno, Musopen String Quartet. Brahms Symphony No. 3, III, Musopen Symphony. All public domain.

## Tracks

| File | Piece | Composer (public domain) | Performer | Source | Licence (recording) | What we changed |
|---|---|---|---|---|---|---|
| winter_1.ogg | String Quartet in D major, Op. 64 No. 5 "The Lark", II. Adagio cantabile | Joseph Haydn, 1790 | Musopen String Quartet, 2012 | https://commons.wikimedia.org/wiki/File:Haydn_-_String_Quartet,_Op._64_No._5_in_D_major_'The_Lark'_-_II._Adagio._Cantabile_(Musopen_String_Quartet).flac (source: https://musopen.org/music/5261-string-quartets-hob-iii63-68/) | Public domain: released into the public domain worldwide by Musopen (stated on the file page). Public Domain Mark 1.0 https://creativecommons.org/publicdomain/mark/1.0/ | The opening A-major section and the ornamented reprise with the movement's own ending, leaving out the minor-key middle section: kept 0.18 to 92.70 s and 205.70 to 290.10 s of the 292 s recording, joined with a 0.3 s crossfade inside the general pause between the sections (room tone at both cut points, about -65 dB), 2.5 s fade-in, 1.0 s fade on the decayed last chord, resampled 48 to 44.1 kHz, loudness to -20 LUFS |
| winter_2.ogg | Nocturne in E-flat major, Op. 9 No. 2 | Frédéric Chopin, 1832 | Frank Lévy, piano. Musopen "Set Chopin Free" project, c. 2014 | https://commons.wikimedia.org/wiki/File:Chopin_-_Nocturne_No._2_in_E-flat_major,_Op._9_No._2_(Frank_Levy).flac (source: https://www.kickstarter.com/projects/Musopen/set-chopin-free/posts/1193714) | Public domain: released into the public domain worldwide by Musopen (stated on the file page). Public Domain Mark 1.0 https://creativecommons.org/publicdomain/mark/1.0/ | First 16 bars (A A' B A''), ending at the E-flat cadence before the B section returns: kept 0.85 to 129.15 s of the 271 s recording, 2.5 s fade-in, 5 s fade-out, resampled 96 to 44.1 kHz, loudness to -20 LUFS |
| winter_3.ogg | Gymnopédie No. 1 (Lent et douloureux) | Erik Satie, 1888 | Robin Alciatore, piano (Musopen) | https://commons.wikimedia.org/wiki/File:Erik_Satie_-_gymnopedies_-_la_1_ere._lent_et_douloureux.ogg (source: https://musopen.org) | Public domain (released by the author). Musopen asks for in-line attribution | Unchanged since 1.0.6 (2.5 s fade-in, 5 s fade-out, -20 LUFS). Not re-encoded in 1.0.8 |
| winter_4.ogg | String Quartet No. 2 in D major, III. Notturno (Andante) | Alexander Borodin, 1881 | Musopen String Quartet, 2012 | https://commons.wikimedia.org/wiki/File:Borodin_-_String_Quartet_No._2_in_D_major_-_III._Notturno._Andante_(Musopen_String_Quartet).flac (source: https://musopen.org/music/690-string-quartet-no-2-in-d-major/) | Public domain: released into the public domain worldwide by Musopen (stated on the file page). Public Domain Mark 1.0 https://creativecommons.org/publicdomain/mark/1.0/ | Opening (cello theme, then the violin's answer), ending at the quiet phrase end just before the louder middle section: kept 0.10 to 155.12 s of the 547 s recording, 2.5 s fade-in, 5 s fade-out, resampled 48 to 44.1 kHz, loudness to -20 LUFS |
| winter_5.ogg | Symphony No. 3 in F major, Op. 90, III. Poco allegretto | Johannes Brahms, 1883 | Musopen Symphony (Musopen's 2012 Kickstarter orchestral recordings) | https://commons.wikimedia.org/wiki/File:Brahms_-_Symphony_No._3_in_F_major,_Op._90_-_III._Poco_allegretto_(Musopen_Symphony).flac (source: https://musopen.org/music/66-symphony-no-3-in-f-major-op-90/) | Public domain: released into the public domain worldwide by Musopen (stated on the file page). Public Domain Mark 1.0 https://creativecommons.org/publicdomain/mark/1.0/ | Opening, ending at the diminuendo and breath pause at 2:45: kept 0.20 to 165.40 s of the 370 s recording, 2.5 s fade-in, 5 s fade-out, resampled 48 to 44.1 kHz, loudness to -20 LUFS |

Trim points are in seconds of the source file. Every cut sits in a measured energy dip (a phrase end, breath or general pause), checked with an RMS envelope at 20 to 50 ms resolution, so no note is cut off at its attack. For winter_1 the section boundaries were confirmed from the harmony: energy in the C-sharp and G-sharp bands (A major) dominates the opening and the reprise, and C and G natural dominate the middle section that was left out.

## Measured result (ffmpeg loudnorm / ebur128 on the final files)

| File | Length | Size (bytes) | Integrated | True peak | LRA |
|---|---|---|---|---|---|
| winter_1.ogg | 176.62 s | 2,566,137 | -20.0 LUFS | -3.6 dBTP | 8.6 LU |
| winter_2.ogg | 128.30 s | 1,901,129 | -20.0 LUFS | -3.2 dBTP | 9.5 LU |
| winter_3.ogg | 179.43 s | 2,810,217 | -20.0 LUFS | -2.4 dBTP | 11.0 LU |
| winter_4.ogg | 155.02 s | 2,267,108 | -20.0 LUFS | -3.3 dBTP | 7.3 LU |
| winter_5.ogg | 165.20 s | 2,366,568 | -20.0 LUFS | -3.3 dBTP | 9.6 LU |
| Total | 804.57 s | 11,911,159 | | | |

The 1.0.6 set (four MIDI renders and the Satie) was 11,993,997 bytes.

## Recipe

- FFmpeg 9.1 (Gyan full build): `atrim` (and `acrossfade` for the winter_1 join), then the fades (`afade`, quarter-sine curve), resampling with SoX (`aresample=44100:resampler=soxr:precision=28`), all in 32-bit float.
- Loudness: two-pass `loudnorm` (I=-20, TP=-2.6, LRA=20), second pass `linear=true`, so the music's own dynamics are kept (every track reported `normalization_type: linear`). For winter_1, winter_2 and winter_5 the gain to -20 LUFS would have pushed a few peaks over the ceiling, so `alimiter` (limit 0.66, attack 5 ms, release 80 ms, no auto level, latency compensated) runs first. A null test against the unlimited signal left a residual of -68 dB RMS (winter_1), -49 dB RMS (winter_2) and -52 dB RMS (winter_5), touching only two to six brief moments.
- Encode: libvorbis q 4.5 (q 4.3 for winter_1, to keep the set under the 1.0.6 size), 44.1 kHz stereo, audio only, `-map_metadata -1 -map_chapters -1`, bitexact, encoder tag removed. The Vorbis comment header holds only the required vendor string ("ffmpeg") and no comments.

## Checks

- Every file is a single logical Ogg Vorbis stream (one beginning-of-stream page, no chaining) at 44.1 kHz stereo.
- Every file decodes end to end with no errors in FFmpeg (`-v error -f null -`), in JOrbis from Mojang's `com.paulscode:codecjorbis:20101023` (the 1.8.9 sound codec), and in `org.jcraft:jorbis:0.0.17`: no holes, no synthesis errors, end of stream reached, sample counts matching `lengths.txt`.
- No sample reaches full scale (highest sample peak below -2.6 dBFS).
- Silence at the start and end is under 0.4 s on every track.
- `lengths.txt` holds the ffprobe durations. The game starts its 5 s crossfade 5 s before each length, which is where each track's own fade-out runs.

## Considered and rejected

- Silent Night ("Silent Nights"), U.S. Air Force Band of the Rockies (recording public domain as a federal work): the concert band arranger is not named, so the arrangement's status is unclear. Used briefly in the first 1.0.8 pass, then replaced by the Haydn.
- Vivaldi, Winter, II. Largo, John Harrison with the Wichita State University Chamber Players: CC BY-SA only (Commons file page).
- Vivaldi, Winter, II. Largo, "The Modena Chamber Orchestra" (Musopen user upload): tagged Public Domain Mark by the uploader, but the file's own metadata names the Orpheus Chamber Orchestra and the Commons page says its pitch was shifted 20 cents. Status unclear.
- Vivaldi, Winter, Air Force Strings (public domain): the first movement only, fast and loud, not calm.
- Tchaikovsky, The Seasons (December, January) on Commons: piano-midi.de MIDI renders, CC BY-SA.
- Tchaikovsky, Nutcracker: no clean modern recording found. Commons has 1930s and 1940s 78 rpm transfers (surface noise), Kevin MacLeod's synthesised versions, a CC BY "Sugar Plum Fairy" taken from a YouTube channel (origin unclear), CC BY-SA piano versions, and U.S. Army and Air Force band "Waltz of the Flowers" transcriptions (loud, arranger not named).
- Polish carols from Wikimedia Polska's "Kolędy polskie" (CC BY 3.0, arrangements by Marcin Kuczewski): the instrumental versions have exactly the length of the sung versions, so they are the sing-along accompaniments, and their loudness range is 15 to 18 LU with loud climaxes.
- O Holy Night, U.S. Air Force Band of the Golden West (public domain, Air Force arranger): loudness range 19.5 LU with a loud climax.
- It Came Upon the Midnight Clear, U.S. Air Force Band Diplomats (public domain): a dense jazz combo mastered to -13.5 LUFS, not calm.
- Lo How a Rose, U.S. Army Band chorus (public domain, Praetorius harmony): sung, with words.
- Kevin MacLeod's carols (CC BY 3.0): synthesised, not real performances.
- Seoul Philharmonic Silent Night, Freie Kirchenmusik Stille Nacht, Greensleeves for solo piano, El Noi de la Mare (guitar), Praetorius brass ensemble, Advent Chamber Orchestra Corelli Christmas Concerto: CC BY-SA.
