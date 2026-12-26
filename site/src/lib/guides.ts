import type { Guide } from "./guideTypes";

const APP_SHOT = { width: 2000, height: 1256 };
const PHONE_SHOT = { width: 780, height: 1688 };

/**
 * The guide pages. Each one answers a search people actually make, in plain words, using only
 * things the app really does. src/prerender.tsx turns each into a static page at /<slug>.
 */
export const GUIDES: Guide[] = [
  {
    slug: "youtube-music-desktop-app-mac",
    title: "YouTube Music desktop app for Mac | dot(.)music",
    description: "A free, open-source YouTube Music app for Mac: one small download for Apple silicon and Intel Macs, with synced lyrics, a menu bar player and media keys.",
    kicker: "YouTube Music for Mac",
    h1: "A YouTube Music desktop app for Mac",
    intro:
      "YouTube Music has no Mac app of its own, only a browser tab. dot(.)music is a free, open-source desktop app that plays your YouTube Music library in a real Mac window, with a menu bar player, media keys and lyrics that light up word by word.",
    sections: [
      {
        heading: "What you get on a Mac",
        paragraphs: [
          "dot(.)music is a native app built with Tauri and Rust, not a browser wrapped in a window. The download is about 21 MB, for Apple silicon and Intel in one app.",
          "You sign in with your own YouTube Music account inside the app, so your library, playlists and history come with you.",
        ],
        list: [
          "A menu bar mini player that is one click away and uses no memory while it is closed",
          "Media keys, AirPods, Control Center and the lock screen, natively",
          "Nine player styles, from Signature and Orbit to Vinyl and Cassette",
          "Word-synced lyrics, and kinetic lyrics that move on the beat",
          "Immersive mode: a full-screen clock, lyrics or artwork across your displays",
          "Updates that install themselves",
        ],
        image: { src: "/shots/app-apple.webp", alt: "dot(.)music on a Mac in the Apple style, playing a song with its lyrics", ...APP_SHOT },
      },
      {
        heading: "How to install it",
        paragraphs: [
          "The fastest way is one Terminal command, shown in the Install section of the homepage. It downloads the latest version from GitHub, checks it, puts it in Applications and opens it, with no security warning.",
          "You can also download the .dmg from the latest GitHub release and drag dot-music into Applications. The app is not yet signed with a paid Apple Developer ID, so the first launch is blocked: open it once, then go to System Settings, Privacy & Security, and click Open Anyway.",
        ],
      },
      {
        heading: "Which Macs it runs on",
        paragraphs: [
          "Macs with Apple silicon (M1 and later) or an Intel processor, on macOS 13 Ventura or newer. One universal app runs natively on both.",
        ],
      },
      {
        heading: "A player that changes with the music",
        paragraphs: [
          "Spin the style wheel at the edge of the screen and the whole player changes: frosted glass in your album's colours, a stark dot matrix look, a record that spins up and coasts to a stop, or a hi-fi cassette deck with piano keys and a tape counter.",
        ],
        image: { src: "/shots/app-vinyl.webp", alt: "dot(.)music in the Vinyl style: a record spinning next to the song's lyrics", ...APP_SHOT },
      },
    ],
    faq: [
      { q: "Is there an official YouTube Music app for Mac?", a: "No. YouTube Music runs in a browser on a Mac. dot(.)music is an independent desktop app for it and is not affiliated with YouTube or Google." },
      { q: "Is dot(.)music free?", a: "Yes. It is free, and the code is on GitHub." },
      { q: "Does it work on Intel Macs?", a: "Yes, since version 1.8.2. The Mac app is universal: it runs natively on Intel and Apple silicon Macs with macOS 13 Ventura or newer." },
      { q: "Do the media keys and AirPods work?", a: "Yes. Media keys, AirPods, Control Center and the lock screen control playback natively." },
    ],
  },
  {
    slug: "youtube-music-desktop-app-windows",
    title: "YouTube Music desktop app for Windows | dot(.)music",
    description: "A free, open-source YouTube Music app for Windows 10 and 11: a small installer with synced lyrics, nine player styles and a phone remote.",
    kicker: "YouTube Music for Windows",
    h1: "A YouTube Music desktop app for Windows",
    intro:
      "dot(.)music is a free, open-source desktop app that plays your YouTube Music library on Windows 10 and 11, in its own window instead of a browser tab. It is the same player as on the Mac, and it updates itself.",
    sections: [
      {
        heading: "What you get on Windows",
        paragraphs: [
          "You sign in with your own YouTube Music account inside the app, so your library, playlists and history come with you. The installer is about 5 MB.",
        ],
        list: [
          "Word-synced lyrics, and kinetic lyrics that move on the beat",
          "Nine player styles, from Signature and Orbit to Vinyl and Cassette",
          "Listen Together rooms for up to 15 people, on Mac, Windows, Linux and Android",
          "A Phone Remote that works over any internet connection",
          "Playlist import from Spotify, Apple Music, Deezer and YouTube",
          "Updates that install themselves",
        ],
        image: { src: "/shots/app-cassette.webp", alt: "dot(.)music in the Cassette style: a hi-fi tape deck with piano keys and a tape counter", ...APP_SHOT },
      },
      {
        heading: "How to install it",
        paragraphs: [
          "Download the Windows installer (.exe) from the Install section of the homepage and open it. It installs dot-music for you and adds it to the Start menu.",
          "The installer is not code-signed yet, so Windows SmartScreen may stop it. Click More info, then Run anyway. You only need to do this once; updates install themselves after that.",
        ],
      },
      {
        heading: "Which PCs it runs on",
        paragraphs: ["64-bit Windows 10 or Windows 11."],
      },
    ],
    faq: [
      { q: "Is there an official YouTube Music app for Windows?", a: "YouTube Music runs in a browser on Windows. dot(.)music is an independent desktop app for it and is not affiliated with YouTube or Google." },
      { q: "Why does Windows warn me when I install it?", a: "The installer isn't code-signed yet, so SmartScreen doesn't recognise it. Click More info, then Run anyway. You only need to do this once." },
      { q: "Is it the same app as on the Mac?", a: "Yes. It is the same player on both, with updates that install themselves." },
      { q: "Is dot(.)music free?", a: "Yes. It is free, and the code is on GitHub." },
    ],
  },
  {
    slug: "youtube-music-synced-lyrics",
    title: "Synced lyrics for YouTube Music | dot(.)music",
    description: "Word-by-word synced lyrics for YouTube Music on Mac, Windows, Linux and Android, plus kinetic lyrics that move on the beat like a lyric video. Free.",
    kicker: "Synced lyrics",
    h1: "Word-synced lyrics for YouTube Music",
    intro:
      "dot(.)music is a free player for YouTube Music where the lyrics light up word by word as the song plays. Turn on kinetic lyrics and they are cut like a music video, moving on the beat.",
    sections: [
      {
        heading: "Lyrics that follow every word",
        paragraphs: [
          "Open a song and its lyrics sit next to the player, with each word lighting up as it is sung. They show in every player style, and in immersive mode they fill a whole display.",
          "Songs whose lyrics have no real timing show as plain text from the top instead of pretending to be in sync. If a song is out of sync, switch it to text and it stays that way.",
        ],
        image: { src: "/shots/app-lyrics.webp", alt: "dot(.)music showing synced lyrics next to the player, with the current line lit", ...APP_SHOT },
      },
      {
        heading: "Kinetic lyrics: your lyrics, cut like a music video",
        paragraphs: [
          "Kinetic lyrics turn the words into moving type. There are five styles: Edit, Fade, Lens, Dust and Typewriter. Auto picks the one that suits the song, and pressing K tries the next.",
          "The look comes from the song's genre: hip hop, romantic, rock, pop, electronic, indie, desi or sufi. Each sets the fonts, colours, grain and motion. A rap track gets big words, a camera that moves with them and a hit on every kick; a love song gets a few words at a time in script and serif, fading from soft to sharp.",
        ],
      },
      {
        heading: "Lyrics on a second screen",
        paragraphs: [
          "Immersive mode puts a big clock, the artwork or large synced lyrics full screen on as many displays as you like. Press I in the app to start it and Esc to go back to the player.",
        ],
        image: { src: "/shots/immersive-lyrics.webp", alt: "Immersive mode: big synced lyrics filling a second display", ...APP_SHOT },
      },
    ],
    faq: [
      { q: "Does YouTube Music have synced lyrics on desktop?", a: "dot(.)music shows word-by-word synced lyrics for YouTube Music songs on Mac, Windows and Linux, next to the player and full screen in immersive mode." },
      { q: "What happens when a song has no timed lyrics?", a: "The lyrics show as plain text from the top. You can also switch any song to text if its timing is off, and it stays that way." },
      { q: "What are kinetic lyrics?", a: "Lyrics shown as moving type that follows the beat, in five styles: Edit, Fade, Lens, Dust and Typewriter. Press K to change the style." },
      { q: "Can I see the lyrics on my phone?", a: "Yes. The Android app has synced lyrics of its own, and the Phone Remote shows live lyrics in any phone's browser while the song plays on your computer." },
    ],
  },
  {
    slug: "listen-to-youtube-music-together",
    title: "Listen to YouTube Music together | dot(.)music",
    description: "Listen to YouTube Music with friends in sync, on computers and Android phones: send a link, and up to 15 people hear the same second of the song. Free.",
    kicker: "Listen Together",
    h1: "Listen to YouTube Music together, in sync",
    intro:
      "Listen Together in dot(.)music lets up to 15 people hear the same moment of the same song, each in their own app, on Mac, Windows, Linux or Android. Start a room, send the link, and everyone's player follows.",
    sections: [
      {
        heading: "How it works",
        paragraphs: [
          "Choose Listen Together in the sidebar and start a room. It begins with what you are already playing, right where it is. Send the invite link, and friends paste it into their own dot(.)music to join.",
          "No audio is sent between you. Each app plays the song itself, and a small relay only passes along what is playing and where, so everyone hears the same moment and the sound stays clean.",
        ],
      },
      {
        heading: "The host decides who controls",
        paragraphs: [
          "The host runs playback and the queue, can let others control it too, and can lock the room or remove someone. Play, pause or skip, and everyone's player follows.",
          "You see everyone's name and photo, and who added each song to the queue.",
        ],
      },
      {
        heading: "What everyone needs",
        paragraphs: [
          "Each person needs dot(.)music on a Mac, a Windows or Linux PC or an Android phone, signed in to their own YouTube Music account. The app is free, so a friend can install it in about a minute and paste your link.",
        ],
        list: ["Up to 15 people in a room", "Works across Mac, Windows, Linux and Android", "The host can hand control to anyone, lock the room or remove someone"],
      },
    ],
    faq: [
      { q: "Can you listen to YouTube Music together with friends?", a: "Yes, with dot(.)music. Start a Listen Together room, send the invite link, and up to 15 people hear the same second of the same song, each in their own app." },
      { q: "Is the audio streamed from the host?", a: "No. No audio is sent between you: each app plays the song itself, and a small relay only passes along what is playing and where." },
      { q: "How many people can join a room?", a: "Up to 15 people, on Mac, Windows, Linux and Android." },
      { q: "Who can control the music?", a: "The host controls playback and the queue, and can let others control it too." },
    ],
  },
  {
    slug: "import-spotify-playlist-to-youtube-music",
    title: "Import a Spotify playlist to YouTube Music | dot(.)music",
    description: "Paste a Spotify, Apple Music, Deezer or YouTube playlist link and dot(.)music finds every song on YouTube Music. Free, on Mac, Windows and Linux.",
    kicker: "Playlist import",
    h1: "Import a Spotify playlist into YouTube Music",
    intro:
      "dot(.)music is a free desktop player for YouTube Music that can bring your playlists with you. Paste a public playlist or album link from Spotify, Apple Music, Deezer or YouTube, or a plain list of songs, and each song is matched on YouTube Music.",
    sections: [
      {
        heading: "How to import a playlist",
        paragraphs: ["It takes one paste, and there is nothing to connect or sign in to on the other service."],
        list: [
          "Copy the link of a public playlist or album from Spotify, Apple Music, Deezer or YouTube",
          "In dot(.)music, open Library and choose Import Playlist",
          "Paste the link, or a plain list of songs",
          "Watch each song get found on YouTube Music, then play the playlist or save it to your library",
        ],
      },
      {
        heading: "Where the playlist is kept",
        paragraphs: [
          "The imported playlist is kept on your computer with its name and cover, ready to play or save to your YouTube Music library.",
          "Songs that can't be found on YouTube Music are counted as not found, so you know what is missing.",
        ],
      },
      {
        heading: "Limits to know about",
        paragraphs: [
          "The playlist or album has to be public. Spotify shares only the first 100 songs of a playlist, so longer Spotify playlists import their first 100.",
        ],
      },
    ],
    faq: [
      { q: "Can I move a Spotify playlist to YouTube Music for free?", a: "Yes. In dot(.)music, paste a public Spotify playlist link in Library, Import Playlist, and each song is matched on YouTube Music. The app is free." },
      { q: "Which services can I import from?", a: "Spotify, Apple Music, Deezer and YouTube playlist or album links, or a plain list of songs." },
      { q: "Is there a limit on playlist length?", a: "Spotify shares the first 100 songs of a playlist, so longer Spotify playlists import their first 100." },
      { q: "Do I have to sign in to Spotify?", a: "No. You only paste a public link." },
    ],
  },
  {
    slug: "youtube-music-phone-remote",
    title: "Control YouTube Music on your PC from your phone",
    description: "Use your phone as a remote for YouTube Music on your Mac or PC: scan a QR code to play, skip, search and read lyrics. Free, nothing to install.",
    kicker: "Phone Remote",
    h1: "Control YouTube Music on your computer from your phone",
    intro:
      "The Phone Remote in dot(.)music turns your phone into a remote for the music playing on your Mac or Windows PC. Scan a QR code, allow it once, and play, skip, search and read lyrics from anywhere.",
    sections: [
      {
        heading: "How to set it up",
        paragraphs: ["There is no app to install on the phone: the remote opens in your phone's browser."],
        list: [
          "In dot(.)music on your computer, open Settings and turn on Phone Remote",
          "Scan the QR code with your phone's camera",
          "On your computer, allow the phone the first time it connects",
          "Add the remote to your Home Screen if you want to keep it",
        ],
        image: { src: "/shots/remote-playing.webp", alt: "The Phone Remote in a phone's browser, showing the song that's playing", ...PHONE_SHOT },
      },
      {
        heading: "What the remote can do",
        paragraphs: [
          "It is the whole player: play, skip and seek, volume, live lyrics, Up Next, and search to play a song now, next or later.",
        ],
        image: { src: "/shots/remote-search.webp", alt: "The Phone Remote's search: play now, play next or add to Up Next", ...PHONE_SHOT },
      },
      {
        heading: "Any network, and private",
        paragraphs: [
          "It works over home Wi-Fi, office Wi-Fi or mobile data. Your phone and computer don't need to be on the same network.",
          "Everything is end-to-end encrypted. A small relay only passes along encrypted messages it can't read, your computer asks before a new phone can connect, and you can disconnect it at any time.",
        ],
      },
    ],
    faq: [
      { q: "Can I control YouTube Music on my computer from my phone?", a: "Yes, with dot(.)music. Turn on Phone Remote in Settings, scan the QR code with your phone, and control playback from your phone's browser." },
      { q: "Do my phone and computer need to be on the same Wi-Fi?", a: "No. The remote works over any internet connection, Wi-Fi or mobile data." },
      { q: "Do I need to install an app on my phone?", a: "No. The remote opens in your phone's browser. You can add it to your Home Screen to keep it." },
      { q: "Is it private?", a: "Yes. Messages are end-to-end encrypted, and your computer asks before a new phone can connect." },
    ],
  },
];
