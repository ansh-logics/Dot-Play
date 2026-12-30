import { FolderPlus, Monitor, RefreshCw, X } from "lucide-react";
import type { DeviceFolder, DeviceSong } from "../../lib/deviceLibrary";
import { addDeviceFolders, addWholeComputer, removeDeviceFolder, scanDeviceSongs } from "../../lib/deviceSongs";
import { countLabel } from "./parts";

/** Whether the song lies in the folder ("/Music" holds "/Music/a.mp3", not "/Music 2/a.mp3"). */
function isInside(song: DeviceSong, folder: DeviceFolder): boolean {
  const root = folder.path.replace(/[\\/]+$/, "");
  return song.path.startsWith(root) && /[\\/]/.test(song.path.charAt(root.length));
}

/** Which folders the page shows: add several, leave one out, look again. */
export function FolderPanel({ folders, songs, scanning }: { folders: DeviceFolder[]; songs: DeviceSong[]; scanning: boolean }) {
  return (
    <section className="dlx-card ondev-panel" aria-label="Your folders">
      <div className="ondev-panel-head">
        <h2 className="dlib-h2">Your folders</h2>
        <div className="ondev-panel-actions">
          <button type="button" className="dlx-pill-btn" onClick={() => void addDeviceFolders()}>
            <FolderPlus size={15} />
            <span>Add folders</span>
          </button>
          {!folders.some((folder) => folder.wholeComputer) && (
            <button type="button" className="dlx-pill-btn" onClick={() => void addWholeComputer()} title="Looks through your whole home folder">
              <Monitor size={15} />
              <span>Whole computer</span>
            </button>
          )}
          <button type="button" className="dlx-pill-btn" onClick={() => void scanDeviceSongs()} disabled={scanning}>
            <RefreshCw size={14} className={scanning ? "ondev-spin" : undefined} />
            <span>{scanning ? "Looking…" : "Look again"}</span>
          </button>
        </div>
      </div>
      <ul className="ondev-folders">
        {folders.map((folder) => (
          <li key={folder.path} className={`ondev-folder${folder.available ? "" : " is-away"}`}>
            <span className="ondev-folder-text">
              <b>{folder.wholeComputer ? "Whole computer" : folder.name}</b>
              <span title={folder.path}>{folder.path}</span>
            </span>
            <span className="ondev-folder-count">
              {folder.available ? countLabel(songs.filter((song) => isInside(song, folder)).length) : "Can't be opened"}
            </span>
            <button
              type="button"
              className="dlx-icon-btn"
              onClick={() => void removeDeviceFolder(folder.path)}
              aria-label={`Stop showing ${folder.name}`}
              title="Stop showing this folder (its files stay)"
            >
              <X size={15} />
            </button>
          </li>
        ))}
        {folders.length === 0 && <li className="dlx-empty">No folders yet. Add the ones your music is in.</li>}
      </ul>
    </section>
  );
}
