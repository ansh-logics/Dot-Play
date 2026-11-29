import type { LucideIcon } from "lucide-react";
import {
  Hourglass,
  Clock,
  Heart,
  Flame,
  CloudRain,
  Moon,
  Sun,
  Star,
  Music,
  Phone,
  Car,
  Banknote,
  House,
  Eye,
  Plane,
  Sparkles,
  Zap,
  Crown,
  Gem,
  Flower2,
  MapPin,
  Wine,
  Gift,
  Camera,
  Smile,
  Skull,
  Ghost,
  Rocket,
  Key,
  Lock,
  Mail,
  MessageCircle,
  Globe,
  Waves,
  Snowflake,
  Wind,
  Umbrella,
  Coffee,
  Bed,
  Footprints,
  Mic,
  Headphones,
  Cloud,
  Mountain,
  Trees,
  Bird,
  Baby,
  Hand,
  Brain,
  Infinity as InfinityIcon,
} from "lucide-react";

const GROUPS: Array<[LucideIcon, string[]]> = [
  [Hourglass, ["wait", "waiting", "intezaar", "intezar", "इंतज़ार"]],
  [Clock, ["time", "minute", "minutes", "hour", "clock", "waqt", "samay", "pal", "वक़्त", "वक्त", "पल"]],
  [Heart, ["heart", "love", "loving", "dil", "pyaar", "pyar", "ishq", "mohabbat", "jaan", "दिल", "प्यार", "इश्क़", "मोहब्बत", "जान"]],
  [Flame, ["fire", "burn", "burning", "flame", "flames", "hot", "aag", "आग"]],
  [CloudRain, ["rain", "raining", "tears", "cry", "crying", "baarish", "barish", "aansu", "बारिश", "आँसू"]],
  [Moon, ["night", "nights", "moon", "raat", "chaand", "chand", "रात", "चाँद"]],
  [Sun, ["sun", "day", "sunshine", "morning", "din", "suraj", "दिन", "सूरज"]],
  [Star, ["star", "stars", "tara", "taare", "तारे"]],
  [Music, ["music", "song", "songs", "sing", "singing", "gaana", "gana", "गाना"]],
  [Phone, ["phone", "call", "calling"]],
  [Car, ["car", "drive", "driving", "ride", "gaadi", "gaddi", "गाड़ी"]],
  [Banknote, ["money", "cash", "paisa", "paise", "पैसा"]],
  [House, ["home", "house", "ghar", "घर"]],
  [Eye, ["eyes", "eye", "see", "look", "aankhein", "ankhiyan", "नज़र", "आँखें"]],
  [Plane, ["fly", "flying", "plane", "udd", "udna"]],
  [Sparkles, ["magic", "dream", "dreams", "sapna", "sapne", "ख़्वाब", "सपना"]],
  [Zap, ["energy", "electric", "lightning", "bijli"]],
  [Crown, ["king", "queen", "crown", "raja", "rani"]],
  [Gem, ["diamond", "diamonds", "ice", "gold"]],
  [Flower2, ["flower", "flowers", "rose", "roses", "phool", "phul", "फूल"]],
  [MapPin, ["city", "street", "streets", "road", "gali", "shehar"]],
  [Wine, ["drink", "drinks", "wine", "whiskey", "daaru", "sharaab"]],
  [Gift, ["gift"]],
  [Camera, ["photo", "picture", "camera"]],
  [Smile, ["smile", "smiling", "happy", "hasi", "muskaan"]],
  [Skull, ["dead", "death", "die", "maut"]],
  [Ghost, ["ghost", "ghosts"]],
  [Rocket, ["rocket", "moonwalk"]],
  [Key, ["key"]],
  [Lock, ["lock", "locked"]],
  [Mail, ["letter", "mail"]],
  [MessageCircle, ["text", "message", "baat", "baatein"]],
  [Globe, ["world", "duniya", "jahan", "दुनिया"]],
  [Waves, ["ocean", "sea", "wave", "waves", "samundar", "dariya", "लहरें"]],
  [Snowflake, ["snow", "cold"]],
  [Wind, ["wind", "hawa", "हवा"]],
  [Umbrella, ["umbrella", "chhatri", "छाता"]],
  [Coffee, ["coffee", "chai"]],
  [Bed, ["bed", "sleep", "sleeping", "neend", "नींद"]],
  [Footprints, ["walk", "walking", "run", "running", "chal", "chalna"]],
  [Mic, ["mic"]],
  [Headphones, ["headphones"]],
  [Cloud, ["sky", "clouds", "cloud", "aasmaan", "asmaan", "baadal", "आसमान"]],
  [Mountain, ["mountain", "mountains", "pahad"]],
  [Trees, ["forest", "trees"]],
  [Bird, ["bird", "birds", "chidiya"]],
  [Baby, ["baby"]],
  [Hand, ["hand", "hands", "haath"]],
  [Brain, ["mind", "brain"]],
  [InfinityIcon, ["forever", "always", "hamesha", "हमेशा"]],
];

/**
 * Normalises lyric text: lowercase, strips non-letters and non-apostrophes,
 * then removes any trailing possessive "'s".
 */
function normalise(text: string): string {
  return text
    .toLowerCase()
    .replace(/’/g, "'")
    .replace(/[^\p{L}\p{M}']/gu, "")
    .replace(/'s$/, "");
}

const ICON_MAP = new Map<string, LucideIcon>();
for (const [icon, words] of GROUPS) {
  for (const word of words) {
    ICON_MAP.set(normalise(word), icon);
  }
}

/** The icon shown beside a lyric word, or null. Matches whole words only. */
export function iconFor(text: string): LucideIcon | null {
  const word = normalise(text);
  if (!word) return null;

  const direct = ICON_MAP.get(word);
  if (direct) return direct;

  if (word.length > 3 && word.endsWith("s")) {
    const singular = word.slice(0, -1);
    const fallback = ICON_MAP.get(singular);
    if (fallback) return fallback;
  }

  return null;
}
