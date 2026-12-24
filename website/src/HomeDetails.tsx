import React, { useState } from "react";
import {
  ArrowUpRight,
  BookOpen,
  Check,
  ChevronRight,
  ExternalLink,
  MonitorPlay,
  Subtitles,
  Users,
} from "lucide-react";

import { SetupGuide, DesktopScreenshots, PartyScreenshot, PersonalSpacePreview } from "./DesktopShowcase";

const tours = {
  Playback: {
    icon: MonitorPlay,
    title: "Adjust subtitles as you watch",
    description: "If the captions appear too early, change the delay in the player. You can also adjust the font, size and colour.",
    details: [
      "Skip intros and queue the next episode",
      "Switch between ExoPlayer and mpv on Android",
      "Try Anime4K on supported devices",
    ],
  },
  Reader: {
    icon: BookOpen,
    title: "Choose a page layout",
    description: "Read manga from right to left, or scroll down for a webtoon. On a wider screen you can fit two pages side by side.",
    details: [
      "Adjust how pages fit the screen",
      "Use Data Saver on mobile networks",
      "Save your place in each chapter",
    ],
  },
  "Watch Party": {
    icon: Users,
    title: "Watch with friends",
    description: "Start a party in the player and send the code to a friend. You can chat beside the video while the episode plays.",
    details: [
      "Keep playback in sync",
      "Choose who can control the video",
      "Start each party with an empty chat",
    ],
  },
};
export default function HomeDetails() {
  const [tour, setTour] = useState<keyof typeof tours>("Playback");
  const [serif, setSerif] = useState(false);
  const current = tours[tour];
  return (
    <>
      <section className="shell section home-tour" aria-labelledby="tour-title" data-reveal>
        <div className="tour-heading">
          <h2 id="tour-title">Player &amp; reader</h2>
          <div
            className="tour-tabs"
            role="tablist"
            aria-label="Explore app features"
          >
            {Object.entries(tours).map(([key, value]) => (
              <button
                key={key}
                role="tab"
                id={`tour-${key.replaceAll(" ", "-")}`}
                aria-selected={tour === key}
                aria-controls="feature-tour-panel"
                onClick={() => setTour(key as keyof typeof tours)}
              >
                <value.icon size={18} />
                {key}
              </button>
            ))}
          </div>
        </div>
        <div
          key={tour}
          className="tour-panel"
          id="feature-tour-panel"
          role="tabpanel"
          aria-labelledby={`tour-${tour.replaceAll(" ", "-")}`}
        >
          {tour === "Reader" ? (
            <div className="reader-shots">
              <img src="/showcase/android-shelf.webp" alt="Manga Spotlight on Android" loading="lazy" />
              <img src="/showcase/android-chapters.webp" alt="Omniscient Reader and the Read button" loading="lazy" />
            </div>
          ) : tour === "Playback" ? (
            <DesktopScreenshots />
          ) : (
            <div className="tour-media"><PartyScreenshot /></div>
          )}
          <div className="tour-copy">
            <h3>{current.title}</h3>
            <p>{current.description}</p>
            <ul>
              {current.details.map((detail) => (
                <li key={detail}>
                  <Check size={17} />
                  {detail}
                </li>
              ))}
            </ul>
            {tour === "Playback" && (
              <div className="tour-subtitle-preview">
                <span className={serif ? "serif" : undefined}>Just one more episode.</span>
                <button
                  type="button"
                  className="subtitle-demo"
                  onClick={() => setSerif((previous) => !previous)}
                >
                  <Subtitles size={16} aria-hidden="true" />
                  {serif ? "Try sans serif" : "Try serif subtitles"}
                </button>
              </div>
            )}
          </div>
        </div>
      </section>
      <section
        className="shell section home-personal"
        aria-labelledby="personal-title"
        data-reveal
      >
        <div className="personal-copy">
          <h2 id="personal-title">Profiles</h2>
          <p>Share an account with up to six profiles. Each person gets their own library and watch history. You can change your avatar and choose an anime banner in the app.</p>
          <div className="profile-actions">
            <a href="/account" className="button primary">Open dashboard <ArrowUpRight size={17} /></a>
            <a href="/covers" className="text-link">Browse banners <ArrowUpRight size={16} /></a>
          </div>
        </div>
        <PersonalSpacePreview />
      </section>
      <section
        className="shell section home-connections"
        aria-labelledby="connections-title"
        data-reveal
      >
        <div className="service-copy">
          <h2 id="connections-title">Integrations</h2>
          <p>Track episodes on AniList, Trakt or Simkl. Link Discord to show friends what you’re watching.</p>
          <a className="text-link" href="/account?tab=plugins">Manage sources <ArrowUpRight size={16} /></a>
        </div>
        <div className="connection-grid">
          {[
            [
              "AniList",
              "Anime lists & progress",
              "https://anilist.co",
              "anilist.svg",
            ],
            [
              "TMDB",
              "Artwork, metadata & cast",
              "https://www.themoviedb.org",
              "tmdb.png",
            ],
            [
              "Trakt",
              "Watch tracking & collections",
              "https://trakt.tv",
              "trakt.svg",
            ],
            ["Simkl", "Watchlists & history", "https://simkl.com", "simkl.svg"],
            [
              "Discord",
              "Your profile & watching activity",
              "https://discord.com",
              "discord.svg",
            ],
            [
              "IntroDB",
              "Intro, recap & outro markers",
              "https://introdb.app",
              "introdb.png",
            ],
          ].map(([name, description, url, logo]) => (
            <a
              key={name}
              className="connection-tile"
              href={url}
              target="_blank"
              rel="noreferrer"
            >
              <span className="connection-logo">
                <img
                  src={`/integrations/${logo}`}
                  alt=""
                  width="28"
                  height="28"
                  loading="lazy"
                />
              </span>
              <div>
                <b>{name}</b>
                <p>{description}</p>
              </div>
              <ExternalLink size={14} />
            </a>
          ))}
        </div>
      </section>
      <SetupGuide />
      <section
        className="shell section home-questions"
        aria-labelledby="questions-title"
        data-reveal
      >
        <div>
          <h2 id="questions-title">
            Common questions
          </h2>
          <a href="/faq" className="text-link">
            All questions & answers <ArrowUpRight size={16} />
          </a>
        </div>
        <div className="faq-list">
          {[
            [
              "Is Anivio free?",
              "Yes. Anivio is free and open source. The creator can grant supporter accounts extra theme options.",
            ],
            [
              "Does the app include anime or manga?",
              "Anivio is a player and reader for the sources you connect. It does not host, store, or supply media. Use sources and content you are authorised to access.",
            ],
            [
              "What carries across my devices?",
              "Your library, progress, sources and some settings sync when you use the same profile. Downloads, permissions and the selected profile stay on each device.",
            ],
            [
              "Can I watch on this website?",
              "No. Use the app to watch anime or read manga. You can manage profiles and synced data here in your browser.",
            ],
          ].map(([question, answer]) => (
            <details key={question}>
              <summary>
                {question}
                <ChevronRight size={18} />
              </summary>
              <p>{answer}</p>
            </details>
          ))}
        </div>
      </section>
    </>
  );
}
