# Winter title-screen music: credits and licences

All five compositions are in the public domain. Every recording or render is public domain, CC0, or made by us with a CC-BY 3.0 piano sample library. Nothing is CC-BY-NC, ND or of unclear status.

## Required attribution (CC-BY 3.0)

Tracks 1, 2, 4 and 5 were rendered with the **Salamander Grand Piano** by Alexander Holm, licensed under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). We used the SF2 version assembled by the FreePats project: https://freepats.zenvoid.org/Piano/acoustic-grand-piano.html (file `SalamanderGrandPiano-SF2-V3+20200602.tar.xz`). The audio was changed: the samples were rendered into new performances with FluidSynth 2.6.3, then given reverb, a fade and loudness normalisation.

Suggested in-client credit line:
> Piano: Salamander Grand Piano by Alexander Holm (CC BY 3.0). Gymnopédie No. 1 recording: Robin Alciatore / Musopen (public domain).

## Tracks

| File | Piece | Composer (public domain) | Recording or render source | Licence | URL |
|---|---|---|---|---|---|
| winter_1.ogg | Silent Night (Stille Nacht) | Franz Xaver Gruber, 1818 | Melody notes and rhythm taken from the CC0 MIDI "Stille Nacht, heilige Nacht.mid" by Rabanus Flavus (Peter Gerloff), transposed to C. Our own piano accompaniment (broken chords; second verse an octave higher). Rendered with Salamander Grand Piano | MIDI: CC0 1.0. Accompaniment and render: ours. Samples: CC BY 3.0 | https://commons.wikimedia.org/wiki/File:Stille_Nacht,_heilige_Nacht.mid |
| winter_2.ogg | What Child Is This (tune: Greensleeves) | Traditional English tune, 16th c.; words William C. Dix, 1865 (not sung) | Note data from the MIDI arrangement "What Child is this.mid" on Wikimedia Commons, re-voiced for solo piano and rendered with Salamander Grand Piano | MIDI: Public domain (per Commons). Samples: CC BY 3.0 | https://commons.wikimedia.org/wiki/File:What_Child_is_this.mid |
| winter_3.ogg | Gymnopédie No. 1 (Lent et douloureux) | Erik Satie, 1888 | Live piano recording by Robin Alciatore, from Musopen | Public domain (released by the author). Musopen asks for in-line attribution | https://commons.wikimedia.org/wiki/File:Erik_Satie_-_gymnopedies_-_la_1_ere._lent_et_douloureux.ogg (source: https://musopen.org) |
| winter_4.ogg | O Christmas Tree (O Tannenbaum) | Traditional German melody; words Ernst Anschütz, 1824 (not sung) | Note data from "O Tannenbaum.mid" on Wikimedia Commons, played twice, rendered for solo piano with Salamander Grand Piano | MIDI: CC0. Samples: CC BY 3.0 | https://commons.wikimedia.org/wiki/File:O_Tannenbaum.mid |
| winter_5.ogg | The First Nowell | Traditional English carol; harmony John Stainer, 1871 | Note data from "First Nowell stainer.mid" (Stainer's four-part harmony) on Wikimedia Commons, played twice with the melody brought out, rendered with Salamander Grand Piano | MIDI: Public domain (per Commons). Samples: CC BY 3.0 | https://commons.wikimedia.org/wiki/File:First_Nowell_stainer.mid |

## Melody verification (first 16 melody notes against an independent score source)

| Track | Rendered melody (first 16 notes) | Reference | Result |
|---|---|---|---|
| winter_1 Silent Night | G4 A4 G4 E4 G4 A4 G4 E4 D5 D5 B4 C5 C5 G4 A4 A4 (all 46 verse notes checked) | CC0 Gerloff MIDI above (in B-flat, transposed +14 semitones) | All 46 notes match |
| winter_2 What Child Is This | E4 G4 A4 B4 C5 B4 A4 F#4 D4 E4 F#4 G4 E4 E4 Eb4 E4 | Commons CC0 "Greensleeves Correct Melody.mid" (G minor): G4 Bb4 C5 D5 E5 D5 C5 A4 F4 G4 A4 Bb4 G4 G4 F#4 G4 | Same intervals except note 5: the render has a minor 6th (C natural), the reference a raised 6th (E natural). Both are standard historical readings; hymnals of What Child Is This (Stainer, 1871) use the natural minor 6th as here. https://commons.wikimedia.org/wiki/File:Greensleeves_Correct_Melody.mid |
| winter_4 O Christmas Tree | D4 G4 G4 G4 A4 B4 B4 B4 B4 A4 B4 C5 F#4 A4 G4 D5 | The standard German melody in G (D, G G G A, B B B, B A B C, F# A G) | Match |
| winter_5 The First Nowell | Stainer soprano: F#4 E4 D4 E4 F#4 G4 A4 B4 C#5 D5 C#5 B4 A4 B4 C#5 D5 | Commons CC0 "First Nowell.mid": F#4 E4 D4 E4 F#4 G4 A4 B4 C#5 D5 C#5 B4 A4 B4 C#5 D5 | All 16 match. https://commons.wikimedia.org/wiki/File:First_Nowell.mid |

## Tools (not shipped)

- FluidSynth 2.6.3, the official Windows release: https://github.com/FluidSynth/fluidsynth/releases/tag/v2.6.3. It was used only to render, and its output carries no licence of its own.
- FFmpeg (libvorbis, loudnorm) for trimming, the 2.5 s fade-in and 5 s fade-out, two-pass loudness normalisation to -20 LUFS with true peak at or below -2.4 dBTP, and the Vorbis encode at q 4.5.

## Technical notes

- Every file is a single logical Ogg Vorbis stream at 44.1 kHz stereo, with no chaining and no tags beyond the encoder vendor string.
- Every file was decoded end to end with JOrbis from Mojang's `codecjorbis-20101023` (the 1.8.9 sound codec) and with `org.jcraft:jorbis:0.0.17`, with no errors.
