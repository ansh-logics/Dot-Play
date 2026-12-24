import { Analytics } from "@vercel/analytics/react";
import { useRepoInfo } from "./lib/github";
import { Android } from "./sections/Android";
import { Community } from "./sections/Community";
import { Hero } from "./sections/Hero";
import { Nav } from "./sections/Nav";
import { BuiltLight, Faq, Footer, Install } from "./sections/Rest";
import { Showcase } from "./sections/Showcase";
import { Snow } from "./sections/Snow";
import { TwoPointZero } from "./sections/TwoPointZero";

export function App() {
  const info = useRepoInfo();
  return (
    <>
      <a className="skip-link" href="#main">Skip to content</a>
      <Nav info={info} />
      <div className="sheet">
        <main id="main">
          <Hero info={info} />
          <TwoPointZero />
          <Showcase />
          <Android info={info} />
          <BuiltLight />
          <Install info={info} />
          <Community />
          <Faq />
        </main>
      </div>
      <Footer info={info} />
      <Snow />
      {/* Vercel Web Analytics: page views, no cookies. */}
      <Analytics />
    </>
  );
}
