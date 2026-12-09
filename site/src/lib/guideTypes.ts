/** A guide page: one static, text-first page about one thing people search for. */
export interface GuideImage {
  /** Path under /shots, e.g. "/shots/app-lyrics.webp". */
  src: string;
  alt: string;
  width: number;
  height: number;
}

export interface GuideSection {
  heading: string;
  paragraphs: string[];
  /** Optional bullet list shown after the paragraphs. */
  list?: string[];
  image?: GuideImage;
}

export interface GuideFaq {
  q: string;
  a: string;
}

export interface Guide {
  /** URL path segment: the page is served at /<slug>. Must match an entry in GUIDE_LINKS. */
  slug: string;
  /** The <title>. Keep it under 60 characters. */
  title: string;
  /** The meta description. Keep it under 160 characters. */
  description: string;
  kicker: string;
  h1: string;
  intro: string;
  sections: GuideSection[];
  faq: GuideFaq[];
}
