import { useEffect, useState } from "react";
import flintMark from "../../assets/brand/flint-icon.svg";
// Flint's news picture: sparks off a campfire (Wes Hicks, Unsplash License), cropped to the news thumbnail.
import flintSparks from "../../assets/news/flint-sparks.jpg";
// The 1.0.1 release banner: the owner's original 1920×1080 PNG, byte for byte (SHA-256 e294ee29…a5910b3e9). The website
// uses the same file as the release's cover.
import cover101 from "../../assets/news/flint-1.0.1-cover.png";
import cover102 from "../../assets/news/flint-1.0.2-cover.png";
import cover103 from "../../assets/news/flint-1.0.3-cover.png";
import cover104 from "../../assets/news/flint-1.0.4-cover.png";
import cover105 from "../../assets/news/flint-1.0.5-cover.png";
import cover106 from "../../assets/news/flint-1.0.6-cover.png";
import cover107 from "../../assets/news/flint-1.0.7-cover.png";
import cover108 from "../../assets/news/flint-1.0.8-cover.png";
import cover109 from "../../assets/news/flint-1.0.9-cover.png";

/**
 * The owner's release covers this build carries (DownloadsVersion Changelogs, 480×270 copies, for the releases it ships notes
 * for): a release's picture without the network, on Home and the News page. A newer release from the feed shows its cover
 * from flintclient.com (`NewsRelease.cover`); a release with neither, or one whose picture fails to load, has the sparks
 * picture.
 */
export const RELEASE_COVERS: Record<string, string | undefined> = { "1.0.1": cover101, "1.0.2": cover102, "1.0.3": cover103, "1.0.4": cover104, "1.0.5": cover105, "1.0.6": cover106, "1.0.7": cover107, "1.0.8": cover108, "1.0.9": cover109 };

/** A release's picture: its cover, whole at 16:9 (never cropped), else Flint's own sparks and mark. */
export function ReleaseArt({ cover }: { cover: string | null | undefined }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => setFailed(false), [cover]);
  if (cover && !failed) {
    return (
      // A cover is always shown whole: its logo is top left and its text runs down the left half.
      <span className="news-art is-banner" aria-hidden="true">
        <img src={cover} alt="" width={480} height={270} decoding="async" loading="lazy" onError={() => setFailed(true)} />
      </span>
    );
  }
  return (
    <span className="news-art" aria-hidden="true">
      <img src={flintSparks} alt="" decoding="async" />
      <img className="news-art-mark" src={flintMark} alt="" />
    </span>
  );
}
