import React, { useEffect, useState } from "react";
import { ArrowUpRight, Check, Cloud, Download, Maximize2, Play, Puzzle, Monitor, Smartphone } from "lucide-react";

const repo = "https://github.com/mdtahseen7/Anivio";
const knownWindowsInstaller = `${repo}/releases/download/v0.1.31%2Bwindows/Anivio-Windows-x64.exe`;
type Release = {
  draft: boolean;
  prerelease: boolean;
  assets: { name: string; browser_download_url: string }[];
};

function useWindowsInstaller() {
  const [installer, setInstaller] = useState(knownWindowsInstaller);
  useEffect(() => {
    const controller = new AbortController();
    fetch("https://api.github.com/repos/mdtahseen7/Anivio/releases?per_page=30",
      { signal: controller.signal })
      .then((response) => response.ok ? response.json() as Promise<Release[]> : [])
      .then((releases) => {
        const asset = releases
          .filter((release) => !release.draft && !release.prerelease)
          .flatMap((release) => release.assets)
          .find(({ name, browser_download_url }) =>
            name === "Anivio-Windows-x64.exe" &&
            browser_download_url.startsWith(`${repo}/releases/download/`));
        if (asset && !controller.signal.aborted) setInstaller(asset.browser_download_url);
      })
      .catch(() => {});
    return () => controller.abort();
  }, []);
  return installer;
}

export function DesktopFeaturePreviews() {
  const windowsInstaller = useWindowsInstaller();
  return (
    <>
      <div className="windows-layout">
        <div>
          <h2>Anivio for Windows</h2>
          <p>Open Continue Watching on your PC to resume an episode you started on your phone. Use the same profile on both devices.</p>
        </div>
        <div className="showcase-watch">
          <div className="showcase-watch-heading">
            <span>Continue Watching</span>
            <Cloud size={17} aria-label="Synced progress" />
          </div>
          <div className="showcase-watch-cards">
            <img src="/showcase/grand-blue.webp" width="418" height="236" loading="lazy"
              alt="Grand Blue Dreaming Season 3, episode 11. Four minutes left." />
            <img src="/showcase/black-clover.webp" width="408" height="231" loading="lazy"
              alt="Black Clover Season 2, episode 8. Airs tomorrow." />
          </div>
        </div>
      </div>
      <div className="desktop-stage">
        <a className="windows-showcase" href="/showcase/windows-home.webp" target="_blank" rel="noreferrer">
          <img src="/showcase/windows-home.webp" width="1600" height="856" loading="lazy"
            alt="Anivio on Windows showing One Piece and Continue Watching. Open full screenshot." />
        </a>
      </div>
      <div id="download" className="install-links">
        <div className="download-platform-actions">
          <a className="download-platform" href={windowsInstaller}>
            <span className="download-platform-icon"><Monitor size={22} /></span>
            <span><strong>Download for Windows</strong><small>x64 installer · .exe</small></span>
            <Download size={18} aria-hidden="true" />
          </a>
          <a className="download-platform" href={`${repo}/releases/latest`}>
            <span className="download-platform-icon"><Smartphone size={22} /></span>
            <span><strong>Download for Android</strong><small>GitHub release · .apk</small></span>
            <Download size={18} aria-hidden="true" />
          </a>
        </div>
        <div className="download-details">
          <a href="/news">Release notes</a>
          <a href={repo}>Build for iOS from source</a>
        </div>
      </div>
    </>
  );
}

type DesktopScreenshot = {
  label: string;
  image: string;
  alt: string;
  width: number;
  height: number;
};

const watchPartyScreenshot: DesktopScreenshot = {
  label: "Watch Party",
  image: "/showcase/desktop-watch-party.webp",
  alt: "Black Clover playing beside the Watch Party panel and playback sharing controls.",
  width: 1600,
  height: 848,
};

const playbackScreenshot: DesktopScreenshot = {
  label: "Playback",
  image: "/showcase/desktop-playback.webp",
  alt: "Black Clover playing in Anivio with subtitles, episode info, and video controls.",
  width: 1424,
  height: 882,
};

const desktopScreenshots: DesktopScreenshot[] = [
  playbackScreenshot,
  {
    label: "Episodes",
    image: "/showcase/desktop-title-details.webp",
    alt: "Black Clover’s title page with a backdrop, playback controls, and the Season 2 episode list.",
    width: 1600,
    height: 820,
  },
  {
    label: "Upscaling",
    image: "/showcase/desktop-video-enhancement.webp",
    alt: "Video enhancement menu with processing mode and output ceiling settings.",
    width: 857,
    height: 453,
  },
  {
    label: "Subtitles",
    image: "/showcase/desktop-subtitles.webp",
    alt: "Subtitle settings with a font picker showing default, sans serif, serif, and monospace.",
    width: 1265,
    height: 749,
  },
];

function ScreenshotFrame({ screenshot }: { screenshot: DesktopScreenshot }) {
  return (
    <a
      className="desktop-screenshot-current"
      href={screenshot.image}
      target="_blank"
      rel="noreferrer"
      aria-label={`Open full-size screenshot of ${screenshot.label}`}
    >
      <img
        key={screenshot.image}
        src={screenshot.image}
        alt={screenshot.alt}
        width={screenshot.width}
        height={screenshot.height}
        loading="lazy"
        decoding="async"
      />
      <span className="desktop-screenshot-expand">
        <Maximize2 size={17} aria-hidden="true" />
      </span>
    </a>
  );
}

export function PartyScreenshot() {
  return <ScreenshotFrame screenshot={watchPartyScreenshot} />;
}

export function DesktopScreenshots() {
  const [selected, setSelected] = useState(0);
  const screenshot = desktopScreenshots[selected];
  return (
    <div className="desktop-screenshots">
      <ScreenshotFrame screenshot={screenshot} />
      <div className="desktop-screenshot-choices" role="group" aria-label="Desktop screenshots">
        {desktopScreenshots.map((shot, index) => (
          <button
            key={shot.image}
            type="button"
            aria-pressed={selected === index}
            onClick={() => setSelected(index)}
          >
            <img
              src={shot.image}
              alt=""
              width={shot.width}
              height={shot.height}
              loading="lazy"
              decoding="async"
            />
            <span>{shot.label}</span>
          </button>
        ))}
      </div>
    </div>
  );
}

export function SetupGuide() {
  return (
    <section id="setup" className="shell section setup-guide" aria-labelledby="setup-title" data-reveal>
      <div className="setup-heading">
        <h2 id="setup-title">Set up Anivio</h2>
        <a className="text-link" href="/docs">Full setup guide <ArrowUpRight size={16} /></a>
      </div>
      <ol className="setup-steps">
        <li>
          <div className="setup-art setup-app" aria-hidden="true">
            <Smartphone />
            <img src="/anivio.png" alt="" width="80" height="80" loading="lazy" />
            <Monitor />
          </div>
          <div className="setup-instruction">
            <h3>Install the app</h3>
            <p>Choose the Android APK for your phone or the Windows installer for your PC.</p>
            <a className="text-link" href="#download">Get Anivio <Download size={16} /></a>
          </div>
        </li>
        <li>
          <div className="setup-art setup-provider" aria-hidden="true">
            <div><Puzzle size={20} /> Anime providers <Check size={17} /></div>
          </div>
          <div className="setup-instruction">
            <h3>Add a provider</h3>
            <p>Open Settings → Content &amp; Discovery. Add a repository you trust and enable a provider.</p>
            <a className="text-link" href="/account?tab=plugins">Manage plugins <ArrowUpRight size={16} /></a>
          </div>
        </li>
        <li>
          <div className="setup-art setup-episode" aria-hidden="true">
            <img src="/showcase/desktop-playback.webp" alt="" loading="lazy" />
            <Play size={40} fill="currentColor" />
          </div>
          <div className="setup-instruction">
            <h3>Play an episode</h3>
            <p>Search for a show, pick an episode and choose a stream. For manga, open a chapter instead.</p>
          </div>
        </li>
      </ol>
    </section>
  );
}

export function PersonalSpacePreview() {
  return (
    <div className="space-showcase">
      <div className="space-showcase-cover">
        <img src="/showcase/switch-profile.webp" width="1500" height="688" loading="lazy" alt="Switching profiles in Anivio" />

      </div>
      <img className="space-showcase-banners" src="/showcase/profile-banners.webp"
        width="1500" height="244" loading="lazy" alt="Choose a profile background from Anivio’s banner gallery." />
    </div>
  );
}
