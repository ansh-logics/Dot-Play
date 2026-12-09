/**
 * Counts how many installs of dot(.)music exist. One Durable Object for the whole app.
 *
 * Each install makes up a random id once and reports it at most once a day. The id says nothing
 * about the person or the machine, and nothing else is stored with it: no address, no account.
 * A new id adds one to the count; a known id only has its "last seen" day updated.
 */
import { DurableObject } from "cloudflare:workers";

const INSTALL_ID = /^[a-f0-9]{32}$/;
const DAY_MS = 86_400_000;
/** An install counts as active if it was seen in this many days. */
const ACTIVE_DAYS = 30;
/** Reports accepted per address per minute, so the count is hard to inflate from one place. */
const REPORTS_PER_MINUTE = 10;

const json = (body: unknown, status = 200): Response =>
  new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json",
      // The count is public, so the website can read it.
      "Access-Control-Allow-Origin": "*",
      "Cache-Control": "public, max-age=300",
    },
  });

/** Durable Object holding one row per install. */
export class Stats extends DurableObject<object> {
  /** Reports per address in the current minute. */
  private reports = new Map<string, { minute: number; count: number }>();

  constructor(ctx: DurableObjectState, env: object) {
    super(ctx, env);
    ctx.storage.sql.exec(
      "CREATE TABLE IF NOT EXISTS installs (id TEXT PRIMARY KEY, first_day INTEGER NOT NULL, last_day INTEGER NOT NULL)",
    );
  }

  private allow(address: string): boolean {
    const minute = Math.floor(Date.now() / 60_000);
    const used = this.reports.get(address);
    if (used && used.minute === minute) return ++used.count <= REPORTS_PER_MINUTE;
    if (this.reports.size > 1000) this.reports.clear();
    this.reports.set(address, { minute, count: 1 });
    return true;
  }

  /** POST /stats/seen (body: the install id) records an install; GET /stats returns the counts. */
  async fetch(request: Request): Promise<Response> {
    const today = Math.floor(Date.now() / DAY_MS);
    const sql = this.ctx.storage.sql;

    if (request.method === "POST") {
      const address = request.headers.get("CF-Connecting-IP") ?? "unknown";
      if (!this.allow(address)) return json({ error: "Too many reports" }, 429);
      const id = (await request.text()).trim();
      if (!INSTALL_ID.test(id)) return json({ error: "Bad id" }, 400);
      sql.exec(
        "INSERT INTO installs (id, first_day, last_day) VALUES (?, ?, ?) ON CONFLICT(id) DO UPDATE SET last_day = excluded.last_day",
        id,
        today,
        today,
      );
      return json({ ok: true });
    }

    if (request.method === "GET") {
      const row = sql
        .exec<{ users: number; active: number }>(
          "SELECT COUNT(*) AS users, COALESCE(SUM(last_day >= ?), 0) AS active FROM installs",
          today - ACTIVE_DAYS,
        )
        .one();
      return json({ users: row.users, activeLast30Days: row.active });
    }

    return json({ error: "Method not allowed" }, 405);
  }
}
