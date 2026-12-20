import { GUIDE_LINKS } from "../lib/guideLinks";
import type { Guide } from "../lib/guideTypes";
import { ISSUES_URL, RELEASES_URL, REPO_URL } from "../lib/github";

/**
 * One guide page. It is rendered to plain HTML at build time (src/prerender.tsx) and ships with
 * no script, so it uses no hooks, no motion and no browser APIs.
 */
export function GuidePage({ guide }: { guide: Guide }) {
  const others = GUIDE_LINKS.filter((link) => link.slug !== guide.slug);
  return (
    <>
      <a className="skip-link" href="#main">Skip to content</a>
      <header className="nav">
        <a href="/" className="logo" aria-label="dot(.)music home">
          dot(<span className="logo-dot" />)music
        </a>
        <nav className="nav-links" aria-label="Site">
          <a href="/#styles">Styles</a>
          <a href="/#features">Features</a>
          <a href="/#install">Install</a>
          <a href="/#faq">FAQ</a>
        </nav>
        <div className="nav-actions">
          <a className="btn btn-ghost hide-sm" href={REPO_URL}>Star on GitHub</a>
          <a className="btn btn-red btn-sm" href="/#install">Download</a>
        </div>
      </header>
      <div className="sheet">
        <main id="main" className="guide">
          <p className="kicker">
            <span className="red-dot" /> {guide.kicker}
          </p>
          <h1 className="guide-title">{guide.h1}</h1>
          <p className="guide-intro">{guide.intro}</p>
          <div className="hero-ctas guide-ctas">
            <a className="btn btn-red btn-lg" href="/#install">Download dot(.)music</a>
            <a className="btn btn-ghost btn-lg" href={REPO_URL}>See the code on GitHub</a>
          </div>
          <p className="guide-meta">Free and open source · Mac (Apple silicon or Intel, macOS 13+) and Windows 10 or 11</p>

          {guide.sections.map((section) => (
            <section key={section.heading} className="guide-section">
              <h2>{section.heading}</h2>
              {section.paragraphs.map((text) => (
                <p key={text}>{text}</p>
              ))}
              {section.list && (
                <ul>
                  {section.list.map((item) => (
                    <li key={item}>{item}</li>
                  ))}
                </ul>
              )}
              {section.image && (
                <figure className="guide-shot">
                  <img
                    src={section.image.src}
                    alt={section.image.alt}
                    width={section.image.width}
                    height={section.image.height}
                    loading="lazy"
                    decoding="async"
                  />
                </figure>
              )}
            </section>
          ))}

          {guide.faq.length > 0 && (
            <section className="guide-section" aria-labelledby="guide-faq-title">
              <h2 id="guide-faq-title">Questions</h2>
              <div className="faq">
                {guide.faq.map((item) => (
                  <details key={item.q} className="faq-item">
                    <summary>{item.q}</summary>
                    <p>{item.a}</p>
                  </details>
                ))}
              </div>
            </section>
          )}

          <section className="guide-section guide-more" aria-labelledby="guide-more-title">
            <h2 id="guide-more-title">More about dot(.)music</h2>
            <ul className="guide-links">
              <li>
                <a href="/">Everything dot(.)music does</a>
              </li>
              {others.map((link) => (
                <li key={link.slug}>
                  <a href={`/${link.slug}`}>{link.label}</a>
                </li>
              ))}
            </ul>
          </section>
        </main>
      </div>
      <footer className="footer">
        <a href="/" className="logo" aria-label="dot(.)music home">
          dot(<span className="logo-dot" />)music
        </a>
        <nav className="footer-links" aria-label="Project">
          <a href={REPO_URL}>GitHub</a>
          <a href={RELEASES_URL}>Releases</a>
          <a href={ISSUES_URL}>Report an issue</a>
        </nav>
        <p className="footer-note">
          Built by Ansh Bhatt · Not affiliated with YouTube or Google · Song titles and cover art belong to their artists and labels.
        </p>
      </footer>
    </>
  );
}
