import { useEffect, useRef, useState } from "react";
import { ArrowDown, BookOpen, CalendarDays, Download, Library, Maximize2 } from "lucide-react";

const views = [
  {
    title: "Pick up mid-episode",
    icon: Library,
    description: "Find your next episode in Continue Watching. Connect AniList to see what’s airing from your planned list, too.",
    shot: "library",
    alt: "Continue Watching and Planned Airing Now shelves in Anivio’s Android library",
  },
  {
    title: "See what airs next",
    icon: CalendarDays,
    description: "Check the release calendar for your shows, filter by sub or dub, and see when an episode has been delayed.",
    shot: "calendar",
    alt: "Anivio’s weekly release calendar with broadcast times and a delayed dub",
  },
  {
    title: "Switch to manga",
    icon: BookOpen,
    description: "Browse trending manga and manhwa, open a chapter and choose continuous scrolling, single pages or a two-page spread.",
    shot: "manga",
    alt: "Anivio’s manga home screen with Overgeared and the Spotlight section",
  },
];

export function AppIntro() {
  return (
    <section className="cinema" aria-labelledby="intro-heading">
      <div className="cinema-sky" aria-hidden="true"><img src="/showcase/black-clover-hero.webp" alt="" /></div>
      <div className="shell cinema-layout">
        <div className="cinema-copy">
          <h1 id="intro-heading">Watch anime.<br/><span>Read manga.</span></h1>
          <p>Anivio is an open-source player for Android and Windows. Connect your providers and sync your watch history across devices.</p>
          <div className="cinema-actions">
            <a className="button primary" href="#download"><Download size={18} /> Download Anivio</a>
            <a className="button ghost" href="#features">Explore the app <ArrowDown size={16} /></a>
          </div>
        </div>
        <div className="devices">
          <img className="handset home-screen" src="/showcase/android-details.webp" alt="Black Clover season details and air date on Android" />
          <img className="handset title-screen" src="/showcase/android-clover.webp" fetchPriority="high" alt="Black Clover on Anivio Home with Continue Watching" />
        </div>
      </div>
    </section>
  );
}

export function AndroidShowcase() {
  const [current, setCurrent] = useState(0);
  const section = useRef<HTMLElement>(null);
  useEffect(() => {
    const root = section.current!;
    const wide = matchMedia("(min-width: 851px) and (min-height: 620px) and (prefers-reduced-motion: no-preference)");
    let frame = 0;
    const update = () => {
      frame = 0;
      if (!wide.matches) return;
      const bounds = root.getBoundingClientRect();
      const range = bounds.height - window.innerHeight;
      const step = Math.round(-bounds.top / range * (views.length - 1));
      setCurrent(Math.max(0, Math.min(views.length - 1, step)));
    };
    const queue = () => {
      if (wide.matches && !frame) frame = requestAnimationFrame(update);
    };
    update();
    wide.addEventListener("change", update);
    window.addEventListener("scroll", queue, { passive: true });
    window.addEventListener("resize", queue);
    return () => {
      cancelAnimationFrame(frame);
      wide.removeEventListener("change", update);
      window.removeEventListener("scroll", queue);
      window.removeEventListener("resize", queue);
    };
  }, []);

  function activate(index: number) {
    const root = section.current!;
    if (getComputedStyle(root.firstElementChild!).position === "sticky") {
      const rect = root.getBoundingClientRect();
      window.scrollTo({ top: window.scrollY + rect.top + (rect.height - innerHeight) * index / (views.length - 1), behavior: "smooth" });
    } else setCurrent(index);
  }

  return (
    <section className="android-tour shell" id="features" ref={section} aria-labelledby="android-heading">
      <div className="android-pinned">
        <div className="android-copy">
          <h2 id="android-heading">Anivio for Android</h2>
          <div className="screen-controls" role="group" aria-label="Android screenshots">
            {views.map(({ title, icon: Icon, description }, index) => (
              <button key={title} aria-pressed={index === current} onClick={() => activate(index)}>
                <Icon size={21} /><span>{title}</span>
                <small>{description}</small>
              </button>
            ))}
          </div>
        </div>
        <div className="android-display">
          {views.map(({ shot, alt }, index) => (
            <div className={"screen-pair " + shot} key={shot} aria-hidden={index !== current}>
              {shot === "library" && <img loading="lazy" src="/showcase/android-home.webp" alt="The Exiled Heavy Knight on Android Home" />}
              {shot === "manga" && <img loading="lazy" src="/showcase/android-shelf.webp" alt="Omniscient Reader in Manga Spotlight" />}
              <img loading="lazy" src={"/showcase/android-" + shot + ".webp"} alt={alt} />
            </div>
          ))}
          <a className="screen-open" href={"/showcase/android-" + views[current].shot + ".webp"}
             target="_blank" rel="noreferrer" aria-label={"Open screenshot in a new tab. " + views[current].alt}>
            <Maximize2 size={18} />
          </a>
        </div>
      </div>
    </section>
  );
}
