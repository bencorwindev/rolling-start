"use strict";

// ------------------------------------------------------------------ connection

// The launch token arrives in the address (#token=...); it's kept for reloads in this tab only
const token = (() => {
  const match = location.hash.match(/token=([0-9a-f]+)/);
  if (match) {
    try { sessionStorage.setItem("token", match[1]); } catch (e) { /* storage unavailable */ }
    history.replaceState(null, "", location.pathname);
    return match[1];
  }
  try { return sessionStorage.getItem("token") || ""; } catch (e) { return ""; }
})();

async function api(path, body) {
  const options = { method: body === undefined ? "GET" : "POST", headers: { "X-Token": token } };
  if (body !== undefined) {
    options.headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch("/api" + path, options);
  } catch (e) {
    throw new Error("The game isn't running. Start it again from your terminal.");
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok)
    throw new Error(data.error || "Request failed (" + response.status + ")");
  return data;
}

// ------------------------------------------------------------------ helpers

const app = document.getElementById("app");
// Adds to the page, skipping empty parts (the browser would print null as text)
const show = (...nodes) => app.append(...nodes.flat().filter(n => n !== null && n !== undefined && n !== false));
// Replaces a node's contents, skipping empty parts the same way
const fill = (node, ...children) => node.replaceChildren(...children.flat().filter(n => n !== null && n !== undefined && n !== false));
const el = (tag, attrs = {}, ...children) => {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (key === "class") node.className = value;
    else if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else if (value !== null && value !== undefined && value !== false) node.setAttribute(key, value === true ? "" : value);
  }
  for (const child of children.flat())
    if (child !== null && child !== undefined && child !== false)
      node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  return node;
};

function toast(message) {
  const box = document.getElementById("toast");
  box.textContent = message;
  box.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { box.hidden = true; }, 6000);
}

// Runs an action with its button disabled; shows any error
async function act(button, action) {
  if (button) button.disabled = true;
  try {
    await action();
  } catch (e) {
    toast(e.message);
  } finally {
    if (button && button.isConnected) button.disabled = false;
  }
}

function raceTime(ms) {
  if (ms === null || ms === undefined) return "";
  const h = Math.floor(ms / 3600000), m = Math.floor(ms / 60000) % 60, s = Math.floor(ms / 1000) % 60, milli = ms % 1000;
  const pad = (v, n = 2) => String(v).padStart(n, "0");
  return (h ? h + ":" + pad(m) : m) + ":" + pad(s) + "." + pad(milli, 3);
}

// Nationality (ISO 3166 alpha-3) to an emoji flag
const ISO2 = { ARG: "AR", AUS: "AU", AUT: "AT", AZE: "AZ", BEL: "BE", BHR: "BH", BRA: "BR", CAN: "CA", CHN: "CN", DNK: "DK", FIN: "FI", FRA: "FR",
  DEU: "DE", HUN: "HU", IND: "IN", ITA: "IT", JPN: "JP", MAR: "MA", MYS: "MY", MEX: "MX", MCO: "MC", NLD: "NL", NZL: "NZ", PRT: "PT", QAT: "QA",
  RUS: "RU", SAU: "SA", SGP: "SG", ZAF: "ZA", KOR: "KR", ESP: "ES", SWE: "SE", CHE: "CH", TUR: "TR", GBR: "GB", ARE: "AE", USA: "US" };
function flag(nationality) {
  const code = ISO2[nationality];
  if (!code) return null;
  return el("span", { class: "flag-emoji", role: "img", "aria-label": nationality }, String.fromCodePoint(...[...code].map(c => 0x1F1E6 + c.charCodeAt(0) - 65)));
}
const trackTag = type => el("span", { class: "tag " + type.toLowerCase() }, type.toLowerCase());
// 1.3: disciplines. Car series race on circuits, kart series on kart tracks, motorbikes on motorbike tracks or circuits.
const SERIES_DISCIPLINES = [["CAR", "Cars"], ["KART", "Karts"], ["MOTORBIKE", "Motorbikes"]];
const TRACK_DISCIPLINES = [["CAR", "Circuit"], ["KART", "Kart track"], ["MOTORBIKE", "Motorbike track"]];
const racesAt = (series, track) => series === track || (series === "MOTORBIKE" && track === "CAR");
const disciplineSelect = (pairs, value) => { const s = el("select", {}, pairs.map(([v, t]) => el("option", { value: v }, t))); s.value = value || "CAR"; return s; };
const disciplineTag = d => d && d !== "CAR" ? el("span", { class: "tag" }, d === "KART" ? "kart track" : "motorbike track") : null;
const disciplineText = d => d === "KART" ? " · karts" : d === "MOTORBIKE" ? " · motorbikes" : "";
const plate = number => number === null || number === undefined ? "" : el("span", { class: "plate" }, number);
const posClass = position => position >= 1 && position <= 3 ? "p" + position : "";
const link = (href, ...children) => el("a", { class: "link", href }, ...children);
const driverA = (id, ...children) => id === null || id === undefined ? el("span", {}, ...children) : link("#/driver/" + id, ...children);
const teamA = (id, ...children) => id === null || id === undefined ? el("span", {}, ...children) : link("#/team/" + id, ...children);
const trackA = (id, ...children) => link("#/track/" + id, ...children);   // 1.4: a layout's ID opens its track with that layout picked
const orgA = (id, ...children) => link("#/org/" + id, ...children);
const driverChip = d => el("span", { class: "chip" }, flag(d.nationality), driverA(d.id, el("span", { class: "code" }, d.code), el("span", { class: "name" }, d.name)));
const teamChip = t => el("span", { class: "chip" }, flag(t.nationality), teamA(t.id, t.name));
function money(amount, signed = false) {
  const abs = Math.abs(amount);
  const text = abs >= 1e6 ? (abs / 1e6).toFixed(abs >= 1e8 ? 0 : 2) + "M" : abs >= 1e3 ? Math.round(abs / 1e3) + "k" : String(abs);
  const sign = amount < 0 ? "−" : signed && amount > 0 ? "+" : "";
  return el("span", { "data-sort": amount, class: "money" + (signed ? (amount < 0 ? " neg" : amount > 0 ? " pos" : "") : (amount < 0 ? " neg" : "")) }, sign + "$" + text);
}

// What a cell sorts by: its own data-sort, else a name or link in it, else its text
function sortValue(cell, num) {
  const marked = cell.getAttribute("data-sort") ?? cell.querySelector("[data-sort]")?.getAttribute("data-sort");
  if (marked !== null && marked !== undefined) return Number(marked);
  const text = (cell.querySelector(".name") || cell.querySelector("a") || cell).textContent.trim();
  if (!num) return text === "–" ? "" : text;
  const n = parseFloat(text.replace("−", "-").replace(/,/g, ""));
  return Number.isNaN(n) ? "" : n;
}

// `sort` makes the headings sort the rows (1.4): numbers biggest first, text A-Z, again to reverse,
// and empty cells always last. `number` is a number column that isn't right-aligned. A heading with `up` starts from the smallest; `fixed` doesn't sort.
// `limit` shows only so many rows until "Show all". `key` remembers the sort while the game is open.
const tableSorts = {};
function table(headers, rows, { sort = false, limit = 0, key = null } = {}) {
  const body = el("tbody", {});
  let order = rows.slice(), by = key && tableSorts[key] || null, all = !limit || rows.length <= limit;
  const box = el("div", {});
  const heads = headers.map((h, i) => {
    if (!sort || h.fixed || !h.label) return el("th", { class: h.num ? "num" : "" }, h.label);
    const button = el("button", { type: "button", class: "sort" }, h.label);
    button.addEventListener("click", () => {
      by = { column: i, down: by && by.column === i ? !by.down : !!(h.num || h.number) && !h.up };
      if (key) tableSorts[key] = by;
      draw();
    });
    return el("th", { class: h.num ? "num" : "" }, button);
  });
  const more = el("button", { type: "button", class: "ghost" }, "Show all " + rows.length);
  more.addEventListener("click", () => { all = true; draw(); });
  const draw = () => {
    if (by && headers[by.column]) {
      const values = new Map(rows.map(r => [r, sortValue(r.children[by.column], headers[by.column].num || headers[by.column].number)]));
      order = rows.slice().sort((x, y) => {
        const [a, b] = [values.get(x), values.get(y)];
        if (a === "" || b === "") return (a === "") - (b === "");
        return (typeof a === "number" && typeof b === "number" ? a - b : String(a).localeCompare(String(b), undefined, { numeric: true })) * (by.down ? -1 : 1);
      });
      heads.forEach((th, i) => i === by.column ? th.setAttribute("aria-sort", by.down ? "descending" : "ascending") : th.removeAttribute("aria-sort"));
    }
    body.replaceChildren(...(all ? order : order.slice(0, limit)));
    more.hidden = all;
  };
  draw();
  box.append(el("div", { class: "table-wrap" }, el("table", {}, el("thead", {}, el("tr", {}, heads)), body)), more);
  return box;
}

// ------------------------------------------------------------------ state and views

let state = null;
const view = { pyramid: null, series: null, tab: "standings", round: null };

async function refresh(newState) {
  state = newState || await api("/state");
  document.getElementById("career").textContent = state.open
    ? state.saveName + " · " + state.year + (state.phase === "IN_SEASON" ? " season" : state.phase === "SETUP" ? " · building the universe" : " offseason")
    : "";
  if (state.open && state.pyramids.length && state.series.length) {
    if (view.pyramid === null || !state.pyramids.some(p => p.id === view.pyramid) || !seriesOf(view.pyramid).length)
      view.pyramid = state.pyramids.find(p => seriesOf(p.id).length).id;
    if (view.series === null || !seriesOf(view.pyramid).some(s => s.id === view.series))
      view.series = seriesOf(view.pyramid)[0].id;
  }
  render();
}

// Browsing pages live in the address (#/drivers, #/driver/5 ...); everything else is the game screen
function route() {
  const parts = location.hash.replace(/^#\/?/, "").split("/").filter(Boolean);
  return { page: parts[0] || "", id: parts[1] === undefined ? null : Number(parts[1]), extra: parts[2] === undefined ? null : Number(parts[2]) };
}

function render() {
  fill(app);
  const nav = document.getElementById("mainnav");
  const browsing = state.open && state.pause !== "SETUP";
  nav.hidden = !browsing;
  document.getElementById("menu").hidden = !state.open;
  document.getElementById("save-as").hidden = !state.open;
  const { page, id, extra } = route();
  for (const a of nav.querySelectorAll("a")) {
    const target = a.getAttribute("href").replace(/^#\/?/, "");
    const current = target === "" ? page === "" : page.startsWith(target.replace(/s$/, "")) || (target === "teams" && page === "org") || (target === "news" && page === "preview") || (target === "history" && (page === "table" || page === "classes" || page === "class"));
    if (current) a.setAttribute("aria-current", "page"); else a.removeAttribute("aria-current");
  }
  if (!state.open) return renderMenu();
  if (browsing && page) {
    const pages = { news: renderNews, fame: renderFame, records: renderRecords, drivers: renderDrivers, driver: () => renderDriver(id), teams: renderTeams, team: () => renderTeam(id),
      tracks: renderTracks, track: () => renderTrack(id), org: () => renderOrg(id), orgs: renderOrgs, preview: () => renderPreview(id, extra), classes: renderClasses, class: () => renderClass(id), history: renderHistory, table: () => renderTable(id, extra) };
    if (pages[page]) {
      window.scrollTo(0, 0);
      return Promise.resolve(pages[page]()).catch(e => fill(app, el("h1", {}, "Not found"), el("p", { class: "sub" }, e.message)));
    }
  }
  switch (state.pause) {
    case "SETUP": return renderSetup();
    case "IN_SEASON":
    case "SEASON_OVER": return renderSeason();
    case "ADDITIONS": return renderAdditions();
    case "NEW_TEAMS": return renderNewTeams();
    case "CALENDARS": return renderCalendars();
    default: return renderStuck();
  }
}

// ------------------------------------------------------------------ main menu

async function renderMenu() {
  const name = el("input", { id: "save-name", placeholder: "My career", maxlength: 40 });
  const start = el("button", { type: "button" }, "Start");
  start.addEventListener("click", () => act(start, async () => refresh(await api("/new-quick", { name: name.value.trim() }))));
  const saves = el("ul", { class: "list" }, el("li", { class: "muted" }, "Loading…"));
  show(
    el("h1", {}, "Lights out"),
    el("p", { class: "sub" }, "Build a racing universe and watch careers unfold, season after season."),
    el("div", { class: "grid" },
      el("section", { class: "panel" },
        el("h2", {}, "Quick start"),
        el("p", { class: "muted" }, "A ready-made universe: three series of ten teams, generated drivers, the first season about to begin."),
        el("div", { class: "form" }, el("label", { for: "save-name" }, "Save name", name), start)),
      buildOwnPanel(),
      el("section", { class: "panel" }, el("h2", {}, "Continue a career"), saves)));
  try {
    const list = await api("/saves");
    fill(saves, ...(list.length ? list.map(save => {
      const load = el("button", { type: "button", class: "small" }, "Load");
      load.addEventListener("click", () => act(load, async () => refresh(await api("/load", { name: save.name }))));
      const remove = el("button", { type: "button", class: "small ghost", "aria-label": "Delete " + save.name }, "Delete");
      remove.addEventListener("click", () => {
        if (!confirm("Delete \"" + save.name + "\" for good? This can't be undone.")) return;
        act(remove, async () => { await api("/delete-save", { name: save.name }); toast("Deleted " + save.name); render(); });
      });
      return el("li", {}, el("span", {}, save.name, el("span", { class: "muted" }, " · " + new Date(save.modifiedMillis).toLocaleString())),
        el("span", { class: "actions" }, load, remove));
    }) : [el("li", { class: "muted" }, "No saved careers yet.")]));
  } catch (e) {
    fill(saves, el("li", { class: "muted" }, e.message));
  }
}

// ------------------------------------------------------------------ the season

// A pyramid's series, top tier first
const seriesOf = pyramidId => state.series.filter(s => s.pyramidId === pyramidId).sort((a, b) => a.tier - b.tier || a.id - b.id);

// Pyramid tabs (only when there's more than one), then that pyramid's series by tier
function seriesNav(onChange) {
  const nav = el("div", { class: "nav" });
  if (state.pyramids.length > 1)
    nav.append(el("div", { class: "tabs pyramids", role: "tablist", "aria-label": "Pyramids" }, state.pyramids.map(p => {
      const tab = el("button", { type: "button", role: "tab", "aria-selected": String(p.id === view.pyramid), title: p.name },
        window.matchMedia("(max-width: 600px)").matches ? p.abbreviation : p.name);
      tab.addEventListener("click", () => { view.pyramid = p.id; view.series = seriesOf(p.id)[0].id; view.round = null; onChange(); });
      return tab;
    })));
  nav.append(el("div", { class: "tabs", role: "tablist", "aria-label": "Series" }, seriesOf(view.pyramid).map(s => {
    const label = s.hostSeriesId != null ? (state.series.find(h => h.id === s.hostSeriesId)?.abbreviation || "") + " " + s.className : s.name + (s.className ? " " + s.className : "");
    const tab = el("button", { type: "button", role: "tab", "aria-selected": String(s.id === view.series), title: s.name }, el("span", { class: "tier" }, s.tier), label);
    tab.addEventListener("click", () => { view.series = s.id; view.round = null; onChange(); });
    return tab;
  })));
  return nav;
}

const pyramidName = id => state.pyramids.find(p => p.id === id).name;
const crumb = series => el("p", { class: "crumb" }, pyramidName(series.pyramidId) + " › " + series.name);

function renderSeason() {
  const inSeason = state.pause === "IN_SEASON";
  const next = el("button", { type: "button" }, "Next round");
  next.addEventListener("click", () => act(next, async () => { view.round = null; refresh(await api("/round", {})); }));
  const finish = el("button", { type: "button", class: inSeason ? "ghost" : "" }, inSeason ? "Simulate rest of season" : "Close the season");
  finish.addEventListener("click", () => act(finish, async () => { view.round = null; view.tab = "standings"; refresh(await api("/finish-season", {})); }));
  const done = state.completedRounds, total = state.roundCount;
  const bar = (run, races) => el("div", { class: "progress", role: "progressbar", "aria-valuemin": 0, "aria-valuemax": races, "aria-valuenow": run },
    el("div", { style: "width:" + (races ? 100 * run / races : 100) + "%" }));
  // One bar per pyramid when there are several (their calendars can differ in length)
  const progress = state.pyramids.length > 1
    ? state.pyramids.map(p => {
        const races = Math.max(...seriesOf(p.id).map(s => s.races));
        const run = Math.max(...seriesOf(p.id).map(s => s.racesRun));
        return el("div", { class: "progress-row" }, el("span", { class: "progress-label" }, p.name), bar(run, races), el("span", { class: "muted" }, run + "/" + races));
      })
    : [bar(done, total)];
  show(
    el("h1", {}, state.year + " season"), state.completedRounds === 0 ? el("p", { class: "sub" }, link("#/preview/" + state.year + "/" + view.series, "Read the season preview →")) : null,
    el("p", { class: "sub" }, inSeason ? "Week " + (state.nextWeek ?? done + 1) + " of " + (state.weekCount || total) + " is next." : "Chequered flag: every round has run. Close the season to crown the champions and begin the offseason."),
    el("div", { class: "panel flag" }, el("div", { class: "actions" }, inSeason ? next : null, finish), progress),
    latestPanel(),
    seriesPanel());
}

function seriesPanel() {
  const panel = el("section", { class: "panel" });
  const draw = () => {
    const series = state.series.find(s => s.id === view.series);
    const viewTabs = el("div", { class: "tabs" }, ["standings", "results"].map(t => {
      const b = el("button", { type: "button", "aria-selected": String(view.tab === t), disabled: t === "results" && series.racesRun === 0 }, t === "standings" ? "Standings" : "Race results");
      b.addEventListener("click", () => { view.tab = t; draw(); });
      return b;
    }));
    const body = el("div", {}, el("p", { class: "muted" }, "Loading…"));
    fill(panel, seriesNav(draw), viewTabs, body);
    (view.tab === "results" && series.racesRun > 0 ? fillResults(body, series) : fillStandings(body, series)).catch(e => fill(body, el("p", { class: "muted" }, e.message)));
  };
  draw();
  return panel;
}

async function fillStandings(body, series) {
  const data = await api("/standings?series=" + series.id);
  if (!data.drivers.length) {
    fill(body, crumb(series), el("p", { class: "muted" }, "No races yet."));
    return;
  }
  const chart = await pointsChart(series.id, data.year).catch(() => null);
  const p = data.playoffs;
  fill(body, 
    crumb(series),
    chart,
    el("h2", {}, (data.final ? "Final standings " : "Standings ") + data.year, data.specPercent != null ? " " : null, specTag(data)),
    p ? el("p", { class: "muted" }, playoffNote(p)) : null,
    el("div", { class: "grid" },
      table([{ label: "Pos" }, { label: "No." }, { label: "Driver" }, { label: "Team" }, ...(p && p.started ? [{ label: "Playoffs" }] : []), { label: "Pts", num: true }],
        data.drivers.map((d, i) => el("tr", { class: posClass(d.position) + (p && p.started && p.advancing && i === p.advancing ? " cut" : "") },
          el("td", { class: "pos" }, d.position), el("td", {}, plate(d.number)),
          el("td", {}, flag(d.nationality), driverA(d.id, el("span", { class: "code" }, d.code), el("span", { class: "name" }, d.name))),
          el("td", { class: "muted" }, teamA(d.teamId, d.team)), p && p.started ? el("td", {}, playoffCell(d)) : null, el("td", { class: "num pts" }, d.points)))),
      table([{ label: "Pos" }, { label: "Team" }, { label: "Pts", num: true }],
        data.teams.map(t => el("tr", { class: posClass(t.position) },
          el("td", { class: "pos" }, t.position), el("td", {}, flag(t.nationality), teamA(t.id, t.name)), el("td", { class: "num pts" }, t.points))))));
}

// " · week 22", " · week 22 · race 2" for a series' later races that week, or nothing when the week is the race number
function weekLabel(series, i) {
  const weeks = series.raceWeeks || series.raceRounds;
  const week = weeks[i];
  const nth = weeks.slice(0, i + 1).filter(w => w === week).length;
  if (nth > 1) return " · week " + week + " · race " + nth;
  return week !== i + 1 ? " · week " + week : "";
}

async function fillResults(body, series) {
  const rounds = series.raceRounds.slice(0, series.racesRun);   // the weekend of each race run
  const round = view.round && rounds.includes(view.round) ? view.round : rounds[rounds.length - 1];
  const data = await api("/results?series=" + series.id + "&round=" + round);
  const picker = el("select", { "aria-label": "Race" }, rounds.map((weekend, i) =>
    el("option", { value: weekend, selected: weekend === round }, "Race " + (i + 1) + " · " + (series.raceTitles?.[i] ?? "") + weekLabel(series, i))));
  picker.addEventListener("change", () => { view.round = Number(picker.value); fillResults(body, series); });
  const winner = data.entries[0];
  const s = data.summary;
  const who = d => d ? el("span", {}, flag(d.nationality), driverA(d.id, el("span", { class: "code" }, d.code), el("span", { class: "name" }, d.name))) : "–";
  const margin = s.marginMillis !== undefined ? "by " + raceTime(s.marginMillis).replace(/^0:/, "") + "s" : s.marginLaps !== undefined ? "by " + s.marginLaps + (s.marginLaps === 1 ? " lap" : " laps") : "";
  const summary = el("div", { class: "summary" },
    el("div", { class: "stat" }, el("span", {}, "Winner"), el("b", {}, who(s.winner)),
      el("div", { class: "muted" }, margin, s.fromPole ? " · from pole" : "", s.firstWin ? el("span", { class: "tag purple" }, "First win") : null)),
    el("div", { class: "stat" }, el("span", {}, "Pole"), el("b", {}, who(s.pole))),
    el("div", { class: "stat" }, el("span", {}, "Fastest lap"), el("b", { class: "time-purple" }, who(s.fastestLap))),
    s.climber ? el("div", { class: "stat" }, el("span", {}, "Biggest climber"), el("b", {}, who(s.climber)),
      el("div", { class: "gain up" }, "▲" + s.climbed + " · P" + s.climberFrom + " → P" + s.climberTo)) : null,
    el("div", { class: "stat" }, el("span", {}, "On the lead lap"), el("b", {}, s.leadLap ?? "–"),
      el("div", { class: "muted" }, s.retirements.length + (s.retirements.length === 1 ? " retirement" : " retirements"))),
    ...s.stages.map(st => el("div", { class: "stat" }, el("span", {}, "Stage " + st.stage), el("b", {}, who(st.winner)), el("div", { class: "muted" }, "ends lap " + st.endLap))));
  const staged = s.stages.length > 0;
  fill(body, 
    crumb(series),
    el("div", { class: "actions" }, picker, el("h2", { style: "margin:0" }, flag(data.country), data.raceName || trackA(data.trackId, data.track)), trackTag(data.trackType),
      el("span", { class: "muted" }, data.raceName ? [trackA(data.trackId, data.track), " · "] : null, data.laps + " laps")),
    summary,
    table([{ label: "Pos" }, { label: "No." }, { label: "Driver" }, { label: "Team" }, { label: "Grid", num: true }, { label: "+/-", num: true }, { label: "Time / status" },
      ...(staged ? [{ label: "Stage pts", num: true }] : []), { label: "Pts", num: true }],
      data.entries.map(e => {
        let time = e.status;
        if (e.position === 1) time = raceTime(e.timeMillis);
        else if (e.status === "Finished" && winner && e.laps === winner.laps) time = "+" + raceTime(e.timeMillis - winner.timeMillis);
        else if (e.status === "Finished" && winner) time = "+" + (winner.laps - e.laps) + (winner.laps - e.laps === 1 ? " lap" : " laps");
        const gained = e.position && e.grid ? e.grid - e.position : null;
        return el("tr", { class: posClass(e.position) },
          el("td", { class: "pos" }, e.position ?? "–"), el("td", {}, plate(e.number)),
          el("td", {}, crewCell(e), e.guest ? el("span", { class: "tag" }, "Guest") : null,
            e.pole ? el("span", { class: "tag purple" }, "Pole") : null, e.fastestLap ? el("span", { class: "tag purple" }, "Fastest lap") : null),
          el("td", { class: "muted" }, teamA(e.teamId, e.team)), el("td", { class: "num" }, e.grid ?? "–"),
          el("td", { class: "num" }, gained === null || gained === 0 ? "" : el("span", { class: "gain " + (gained > 0 ? "up" : "down") }, (gained > 0 ? "▲" : "▼") + Math.abs(gained))),
          el("td", {}, time), staged ? el("td", { class: "num" }, e.stagePoints || "") : null, el("td", { class: "num pts" }, e.points));
      })),
    data.overall ? overallTable(data.overall) : null);
}

// ------------------------------------------------------------------ the offseason

function offseasonHeader(title, text) {
  show(el("h1", {}, (state.year + 1) + " offseason"), el("p", { class: "sub" }, title + " — " + text));
}

async function championsPanel() {
  const panel = el("section", { class: "panel flag" }, el("h2", {}, "Champions"));
  const list = await api("/champions");
  if (!list.length) return null;
  panel.querySelector("h2").textContent = list[0].year + " champions";
  panel.append(el("div", { class: "champions" }, list.map(c => el("div", { class: "champion" },
    el("div", { class: "series" }, (state.pyramids.length > 1 ? c.pyramid + " › " : "") + c.series),
    el("div", { class: "who" }, flag(c.driverNationality), driverA(c.driverId, c.driver), c.coChampions?.length ? el("span", { class: "muted" }, " with " + c.coChampions.join(", ")) : null),
    el("div", { class: "team" }, c.driverPoints + " pts · Teams: ", flag(c.teamNationality), teamA(c.teamId, c.team), " (" + c.teamPoints + ")")))));
  return panel;
}

async function renderAdditions() {
  offseasonHeader("Universe changes", "finances are settled, ratings have changed, retirements and cuts are done.");
  const champions = await championsPanel().catch(() => null);
  if (champions) show(champions);
  const go = el("button", { type: "button" }, "Continue");
  go.addEventListener("click", () => act(go, async () => refresh(await api("/offseason/finish-additions", {}))));
  const forms = el("div", {});
  const drawForms = async universe => fill(forms, ...await structurePanels(universe || await api("/universe"), drawForms));
  await drawForms();
  show(
    latestPanel(),
    el("section", { class: "panel flag" },
      el("h2", {}, "Your additions"),
      el("p", { class: "muted" }, "Add pyramids, series or tracks, or rename things and change series settings below, if you like. A new series, or a raised minimum, brings teams you'll name next; a new series also needs a calendar. Scoring systems come after that, with the calendars, once the grids are known. When you're done, continue."),
      el("div", { class: "actions" }, go)),
    forms,
    addDriverPanel(await api("/universe"), await nationalities(), () => {}),
    await shutDownPanel(),
    seriesPanel());
}

// Step 4: shut down a team or a whole organization, whatever its money (can't be undone)
async function shutDownPanel() {
  const [teams, orgs] = await Promise.all([api("/teams"), api("/organizations")]);
  const order = orderedSeries(state.pyramids, state.series).map(s => s.id);
  const active = teams.filter(t => t.active).sort((a, b) => order.indexOf(a.seriesId) - order.indexOf(b.seriesId) || a.name.localeCompare(b.name));
  const live = orgs.filter(o => o.active).sort((a, b) => a.name.localeCompare(b.name));
  const team = el("select", {}, active.map(t => el("option", { value: t.id }, t.name + " (" + t.series + ")")));
  const org = el("select", {}, live.map(o => el("option", { value: o.id }, o.name + " (" + o.teams + (o.teams === 1 ? " team)" : " teams)"))));
  const teamGo = el("button", { type: "button", class: "ghost" }, "Shut down team");
  teamGo.addEventListener("click", () => {
    const chosen = active.find(t => String(t.id) === team.value);
    if (chosen && confirm("Shut down " + chosen.name + "? Its drivers become free agents. This can't be undone."))
      act(teamGo, async () => refresh(await api("/offseason/shut-down-team", { teamId: chosen.id })));
  });
  const orgGo = el("button", { type: "button", class: "ghost" }, "Shut down organization");
  orgGo.addEventListener("click", () => {
    const chosen = live.find(o => String(o.id) === org.value);
    if (chosen && confirm("Shut down " + chosen.name + " and all " + chosen.teams + " of its teams? Its academy closes. This can't be undone."))
      act(orgGo, async () => refresh(await api("/offseason/shut-down-organization", { organizationId: chosen.id })));
  });
  return el("section", { class: "panel" },
    el("h2", {}, "Shut down"),
    el("p", { class: "muted" }, "Close a team or a whole organization, whatever its money. Contracts for coming seasons end and the drivers go to the market; a series left below its minimum gets a new team to name next."),
    el("div", { class: "form" }, el("label", {}, "Team", team), teamGo),
    el("div", { class: "form" }, el("label", {}, "Organization", org), orgGo));
}

async function renderNewTeams() {
  offseasonHeader("New teams", "name each team joining next season.");
  const [info, nations] = await Promise.all([api("/offseason/pending-teams"), api("/nationalities")]);
  const { teams, organizations } = info[0];
  teams.forEach((team, index) => {
    const name = el("input", { maxlength: 60, placeholder: "Team name" });
    const nation = el("select", {}, nations.map(n => el("option", { value: n.code }, n.name)));
    const owner = el("select", {}, el("option", { value: "" }, "A new organization…"), organizations.map(o => el("option", { value: o.id }, o.name)));
    const orgName = el("input", { maxlength: 60, placeholder: "Organization name" });
    const orgLabel = el("label", {}, "New organization", orgName);
    owner.addEventListener("change", () => { orgLabel.hidden = owner.value !== ""; });
    const save = el("button", { type: "button" }, "Found team");
    save.addEventListener("click", () => act(save, async () => {
      const body = { seriesId: team.seriesId, kind: team.kind, name: name.value.trim(), nationality: nation.value };
      if (owner.value === "") body.organizationName = orgName.value.trim();
      else body.organizationId = Number(owner.value);
      refresh(await api("/offseason/name-team", body));
    }));
    show(el("section", { class: "panel" },
      el("h2", {}, team.series + (team.kind === "REQUIRED" ? " needs a team" : " expands"), el("span", { class: "badge" }, (index + 1) + " of " + teams.length)),
      el("div", { class: "form" },
        el("label", {}, "Team name", name), el("label", {}, "Nationality", nation),
        el("label", {}, "Owner", owner), orgLabel, save)));
  });
}

// Calendar editing for each series: add races, reorder, remove, and give a race its own length.
// `calendars` maps series ID to track IDs and `lengths` series ID to a parallel list ({ kind, value } or
// null for the series' length); both are edited in place.
function calendarEditor(seriesList, tracks, calendars, lengths, weekends = {}, guests = {}, names = {}) {
  const byId = Object.fromEntries(tracks.map(t => [t.id, t]));
  // Every series week by week, to see clashes (a series racing more than once that week shows ×2, ×3...)
  const overview = el("section", { class: "panel" });
  const drawOverview = () => {
    const by = {};
    seriesList.forEach(s => (weekends[s.id] || []).forEach(w => { by[w] = by[w] || {}; const key = s.abbreviation || s.name; by[w][key] = (by[w][key] || 0) + 1; }));
    const used = Object.keys(by).map(Number).sort((a, b) => a - b);
    const races = w => Object.values(by[w]).reduce((a, b) => a + b, 0);
    fill(overview, el("h2", {}, "Weeks", el("span", { class: "badge" }, used.length ? "season ends after week " + used[used.length - 1] : "none yet")),
      el("p", { class: "muted" }, "Each series races in its own weeks (up to 52), up to 4 times in one week. Weeks with more than one race show them all."),
      el("div", { class: "weekends" }, used.map(w => el("div", { class: "weekend" + (races(w) > 1 ? " busy" : "") }, el("b", {}, w),
        el("span", {}, Object.entries(by[w]).map(([k, n]) => n > 1 ? k + " ×" + n : k).join(" · "))))));
  };
  const panels = seriesList.map(s => {
    const panel = el("section", { class: "panel" });
    if (!lengths[s.id]) lengths[s.id] = calendars[s.id].map(() => null);
    if (!weekends[s.id]) weekends[s.id] = calendars[s.id].map((_, i) => i + 1);
    if (!guests[s.id]) guests[s.id] = calendars[s.id].map(() => false);
    if (!names[s.id]) names[s.id] = calendars[s.id].map(() => null);
    const draw = () => {
      const list = calendars[s.id];
      const own = lengths[s.id];
      const when = weekends[s.id];
      const open = guests[s.id];
      const called = names[s.id];
      drawOverview();
      const add = el("select", { "aria-label": "Add a race to " + s.name }, el("option", { value: "" }, "Add a race…"),
        tracks.filter(t => racesAt(s.discipline || "CAR", t.discipline || "CAR")).map(t => el("option", { value: t.id }, t.name + " (" + t.type.toLowerCase() + (t.discipline && t.discipline !== "CAR" ? ", " + (t.discipline === "KART" ? "kart" : "motorbike") : "") + ")")));
      add.addEventListener("change", () => {
        if (!add.value) return;
        const week = Math.min(52, (when[when.length - 1] || 0) + 1);
        if (when.filter(x => x === week).length >= 4) { toast(s.name + " already races 4 times in week " + week); add.value = ""; return; }
        list.push(Number(add.value)); own.push(null); open.push(false); called.push(null); when.push(week); draw();
      });
      fill(panel, 
        el("p", { class: "crumb" }, s.crumb),
        el("h2", {}, s.name, el("span", { class: "badge" }, list.length + (list.length === 1 ? " race" : " races"))),
        list.length ? null : el("p", { class: "muted" }, "Every series needs at least one race."),
        el("div", { class: "cal" }, list.map((id, i) => {
          const up = el("button", { type: "button", class: "small ghost", "aria-label": "Move up", disabled: i === 0 }, "↑");
          up.addEventListener("click", () => { [list[i - 1], list[i]] = [list[i], list[i - 1]]; [own[i - 1], own[i]] = [own[i], own[i - 1]]; [open[i - 1], open[i]] = [open[i], open[i - 1]]; [called[i - 1], called[i]] = [called[i], called[i - 1]]; draw(); });   // weekends stay in order
          const remove = el("button", { type: "button", class: "small ghost", "aria-label": "Remove" }, "✕");
          remove.addEventListener("click", () => { list.splice(i, 1); own.splice(i, 1); open.splice(i, 1); when.splice(i, 1); called.splice(i, 1); draw(); });
          // The race's week: changing it moves the race into week order (after the series' other races that week)
          const weekend = numberInput(when[i], { min: 1, max: 52, class: "small", "aria-label": "Week", style: "width:4.5em", title: "Week" });
          weekend.addEventListener("change", () => {
            const w = Math.max(1, Math.min(52, Math.round(Number(weekend.value)) || 1));
            if (when.filter((x, j) => j !== i && x === w).length >= 4) { toast(s.name + " already races 4 times in week " + w); weekend.value = when[i]; return; }
            when[i] = w;
            const order = list.map((_, j) => j).sort((a, b) => when[a] - when[b] || (a === i) - (b === i) || a - b);   // a moved race goes last in its new week
            const [l, o, wk, g, c] = [order.map(j => list[j]), order.map(j => own[j]), order.map(j => when[j]), order.map(j => open[j]), order.map(j => called[j])];
            list.splice(0, list.length, ...l); own.splice(0, own.length, ...o); when.splice(0, when.length, ...wk); open.splice(0, open.length, ...g); called.splice(0, called.length, ...c);
            draw();
          });
          // The race's own name; left blank, it's called after the track
          const name = el("input", { class: "small race-name", maxlength: 60, placeholder: byId[id].name, "aria-label": "Race name", title: "Race name (blank: the track's name)" });
          name.value = called[i] || "";
          name.addEventListener("input", () => { called[i] = name.value.trim() || null; });
          return el("div", { class: "cal-row" }, el("span", { class: "muted", style: "flex:0" }, "Wk"), weekend,
            el("span", {}, el("span", { class: "muted" }, (i + 1) + ". "), flag(byId[id].country), byId[id].name, trackTag(byId[id].type), disciplineTag(byId[id].discipline)),
            name, raceLengthControl(own, i, s), guestToggle(open, i), up, remove);
        })),
        el("div", { class: "actions", style: "margin-top:10px" }, add, copyFrom(), ...shifters()));
    };
    // 1.4: another series' races, as they are in the editor now: its weeks, tracks and race names.
    // Lengths stay this series' own, and races on tracks it can't use are left out.
    const copyFrom = () => {
      const from = seriesList.filter(x => x.id !== s.id);
      if (!from.length) return null;
      const pick = el("select", { "aria-label": "Copy another series' calendar to " + s.name }, el("option", { value: "" }, "Copy a calendar…"), from.map(x => el("option", { value: x.id }, x.crumb || x.name)));
      pick.addEventListener("change", () => {
        const other = from.find(x => x.id === Number(pick.value));
        if (!other) return;
        if (!(calendars[other.id] || []).length) { toast(other.name + " has no races yet"); pick.value = ""; return; }
        const fits = calendars[other.id].map((id, i) => i).filter(i => racesAt(s.discipline || "CAR", byId[calendars[other.id][i]].discipline || "CAR"));
        const left = [...new Set(calendars[other.id].filter((id, i) => !fits.includes(i)).map(id => byId[id].name))];
        if (!fits.length) { toast(s.name + " can't race on any of " + other.name + "'s tracks"); pick.value = ""; return; }
        if (calendars[s.id].length && !confirm("Replace " + s.name + "'s calendar with " + other.name + "'s?")) { pick.value = ""; return; }
        const put = (target, values) => target.splice(0, target.length, ...values);
        put(calendars[s.id], fits.map(i => calendars[other.id][i]));
        put(weekends[s.id], fits.map(i => (weekends[other.id] || [])[i] ?? i + 1));
        put(names[s.id], fits.map(i => (names[other.id] || [])[i] ?? null));
        put(lengths[s.id], fits.map(() => null));
        put(guests[s.id], fits.map(() => false));
        draw();
        toast(fits.length + (fits.length === 1 ? " race" : " races") + " copied from " + other.name + (left.length ? ". Left out, as " + s.name + " can't race there: " + left.join(", ") : ""));
      });
      return pick;
    };
    // 1.4: the whole calendar earlier or later
    const shifters = () => {
      const when = weekends[s.id];
      if (!when.length) return [];
      const by = numberInput(1, { min: 1, max: 51, class: "small", "aria-label": "Weeks to move", style: "width:4.5em" });
      const move = (label, sign) => {
        const b = el("button", { type: "button", class: "small ghost" }, label);
        b.addEventListener("click", () => {
          const n = sign * Math.round(Number(by.value));
          if (!n) return;
          const first = Math.min(...when) + n, last = Math.max(...when) + n;
          if (first < 1 || last > 52) return toast("That would put a race in week " + (first < 1 ? first : last) + "; weeks run from 1 to 52");
          when.forEach((w, i) => { when[i] = w + n; });
          draw();
        });
        return b;
      };
      return [el("span", { class: "muted" }, "Move all races by"), by, el("span", { class: "muted" }, "weeks"), move("Earlier", -1), move("Later", 1)];
    };
    draw();
    return panel;
  });
  drawOverview();
  return [overview, ...panels];
}

// Whether a race takes guest entries from teams in other series that have the weekend off
function guestToggle(open, i) {
  const box = el("input", { type: "checkbox", "aria-label": "Open to guests" });
  box.checked = !!open[i];
  box.addEventListener("change", () => { open[i] = box.checked; });
  return el("label", { class: "check guest", title: "Open to guest entries" }, box, "Guests");
}

// One race's length: the series' own, or laps, km or hours of its own
function raceLengthControl(own, i, series) {
  const kind = el("select", { class: "small", "aria-label": "Race length" },
    el("option", { value: "" }, series.lengthKind ? "Series (" + lengthText(series) + ")" : "Series length"),
    el("option", { value: "LAPS" }, "Laps"), el("option", { value: "DISTANCE" }, "km"), el("option", { value: "MILES" }, "Miles"), el("option", { value: "TIME" }, "Hours"));
  const shown = l => lengthShown(l.kind, l.value);
  const value = numberInput(own[i] ? shown(own[i]) : "", { min: 0.1, step: "any", class: "small", "aria-label": "Length", style: "width:6em" });
  value.hidden = !own[i];
  if (own[i]) kind.value = own[i].kind;
  const store = () => {
    if (!kind.value) { own[i] = null; value.hidden = true; return; }
    value.hidden = false;
    const n = Number(value.value);
    own[i] = n > 0 ? { kind: kind.value, value: lengthStored(kind.value, n) } : null;
  };
  kind.addEventListener("change", () => { if (kind.value && !value.value) value.value = kind.value === "TIME" ? 6 : kind.value === "LAPS" ? 200 : kind.value === "MILES" ? 500 : 800; store(); });
  value.addEventListener("input", store);
  return el("span", { class: "race-length" }, kind, value);
}

// Series in pyramid order (by prestige), each by tier, with their "Pyramid › Series" label
function orderedSeries(pyramids, series) {
  const sorted = [...pyramids].sort((a, b) => b.prestige - a.prestige || a.id - b.id);
  return sorted.flatMap(p => series.filter(s => s.pyramidId === p.id).sort((a, b) => a.tier - b.tier || a.id - b.id)
    .map(s => ({ ...s, crumb: p.name + " › " + s.name })));
}

// 1.3: editing a track: rename (past races keep the old name), and with layouts on, its country,
// type and length from the coming season, or removing one that has never been on a calendar
// mainTrackId is only sent for a layout, so "== null" below also covers a missing one
function trackEditor(tracks, nations, layouts, onSave) {
  const sorted = [...tracks].sort((a, b) => a.name.localeCompare(b.name));
  const isMain = t => tracks.some(x => x.mainTrackId === t.id);
  const layoutName = el("input", { maxlength: 60 });   // 1.4
  const layoutField = field("Layout name", layoutName);
  const separate = el("button", { type: "button", class: "ghost" }, "Make it a separate track");
  const which = el("select", { "aria-label": "Track" }, sorted.map(t => el("option", { value: t.id }, t.name)));
  const name = el("input", { maxlength: 60 });
  const country = el("select", {}, options(nations, n => n.code));
  const type = el("select", {}, ["ROAD", "STREET", "OVAL"].map(t => el("option", { value: t }, t.toLowerCase())));
  const length = numberInput(1, { step: 0.001, min: 0.1 });
  const kind = disciplineSelect(TRACK_DISCIPLINES, "CAR");
  const save = el("button", { type: "button" }, "Save track");
  const remove = el("button", { type: "button", class: "ghost" }, "Remove track");
  const note = el("p", { class: "muted", style: "grid-column:1/-1" });
  const current = () => tracks.find(t => t.id === Number(which.value));
  const load = () => {
    const t = current();
    if (!t) return;
    const layout = t.mainTrackId != null;
    nameField.hidden = layout; layoutField.hidden = !layout && !isMain(t); country.disabled = layout;   // a layout takes its track's name and country
    layoutName.value = t.layoutName || ""; layoutName.placeholder = layout ? "" : "optional, e.g. Oval"; separate.hidden = !layouts || !layout;
    name.value = t.name; country.value = t.country; type.value = t.type; length.value = (t.lengthMetres / 1000).toFixed(3);
    kind.value = t.discipline || "CAR"; kind.disabled = t.used;   // what it's built for is fixed once it's been on a calendar
    remove.hidden = !layouts || t.used || isMain(t);
    note.textContent = (t.earlierNames.length ? "Earlier: " + t.earlierNames.join(", ") + ". " : "") + (layout ? "A layout of " + tracks.find(x => x.id === t.mainTrackId).name + ". " : "") + (t.used ? "Past races keep the length and type they ran on." : isMain(t) ? "" : "Never on a calendar, so it can be removed.");
  };
  which.addEventListener("change", load);
  save.addEventListener("click", () => act(save, async () => {
    const body = { trackId: Number(which.value) };
    if (current().mainTrackId == null) body.name = name.value.trim();
    if (current().mainTrackId != null || isMain(current())) body.layoutName = layoutName.value.trim();
    if (layouts) Object.assign(body, { country: country.value, type: type.value, lengthMetres: Math.round(Number(length.value) * 1000) });
    if (layouts && !current().used) body.discipline = kind.value;
    onSave(await api("/universe/edit-track", body));
    toast("Track saved");
  }));
  remove.addEventListener("click", () => {
    const t = current();
    if (!t || !confirm("Remove " + t.name + "?")) return;
    act(remove, async () => { onSave(await api("/universe/remove-track", { trackId: t.id })); toast(t.name + " removed"); });
  });
  separate.addEventListener("click", () => {
    const t = current();
    if (!confirm("Make " + t.name + " a separate track, called " + t.ownName + "? Its races stay with it.")) return;
    act(separate, async () => { onSave(await api("/universe/separate-layout", { trackId: t.id })); toast(t.ownName + " is a separate track"); });
  });
  const nameField = field("Name", name);
  load();
  if (!sorted.length) return null;
  return el("div", {}, el("h3", {}, layouts ? "Edit a track" : "Rename a track or layout"),
    el("div", { class: "form" }, field("Track", which), nameField, layoutField,
      layouts ? field("Country", country) : null, layouts ? field("Type", type) : null, layouts ? field("Length (km)", length) : null, layouts ? field("Built for", kind) : null,
      note, save, layouts ? separate : null, layouts ? remove : null));
}

// 1.4: a track's layouts: adding one, and joining tracks that are really the same place
function layoutForms(tracks, onSave) {
  const mains = tracks.filter(t => t.mainTrackId == null).sort((a, b) => a.name.localeCompare(b.name));
  if (!mains.length) return null;
  const post = (button, path, body, message) => act(button, async () => { onSave(await api(path, body())); toast(message()); });
  const of = el("select", {}, options(mains));
  const name = el("input", { maxlength: 60, placeholder: "Road Course" });
  const type = el("select", {}, ["ROAD", "STREET", "OVAL"].map(t => el("option", { value: t }, t.toLowerCase())));
  const length = numberInput(4.5, { step: 0.001, min: 0.1 });
  const kind = disciplineSelect(TRACK_DISCIPLINES, "CAR");
  const add = el("button", { type: "button" }, "Add layout");
  add.addEventListener("click", () => post(add, "/universe/layout", () => ({ trackId: Number(of.value), layoutName: name.value.trim(), type: type.value, lengthMetres: Math.round(Number(length.value) * 1000), discipline: kind.value }), () => "Layout added"));

  const single = mains.filter(t => !tracks.some(x => x.mainTrackId === t.id));   // a track with layouts can't become one
  const joining = el("select", {}, options(single));
  const into = el("select", {});
  const joinName = el("input", { maxlength: 60, placeholder: "Road Course" });
  const fillInto = () => {
    const t = single.find(x => x.id === Number(joining.value));
    fill(into, ...options(mains.filter(m => t && m.id !== t.id && m.country === t.country)));
  };
  joining.addEventListener("change", fillInto);
  fillInto();
  const join = el("button", { type: "button" }, "Join");
  join.addEventListener("click", () => post(join, "/universe/join-track", () => ({ trackId: Number(joining.value), mainTrackId: Number(into.value), layoutName: joinName.value.trim() }), () => "Tracks joined"));
  // "Indianapolis Motor Speedway Road Course" is probably a layout of "Indianapolis Motor Speedway"
  const pairs = single.flatMap(t => {
    const m = mains.filter(x => x.id !== t.id && x.country === t.country && t.name.startsWith(x.name + " ")).sort((a, b) => b.name.length - a.name.length)[0];
    return m ? [{ t, m, name: t.name.slice(m.name.length).trim() }] : [];
  });
  return el("div", {}, el("h3", {}, "Layouts"),
    el("p", { class: "muted" }, "A track can have several layouts, like an oval and a road course. Each is picked separately in the calendar, and the track's page shows them together."),
    el("div", { class: "form" }, field("Track", of), field("Layout name", name), field("Type", type), field("Length (km)", length), field("Built for", kind), add),
    single.length && mains.length > 1 ? el("div", {}, el("h3", {}, "Join two tracks"),
      el("p", { class: "muted" }, "Makes one track a layout of another in the same country. Its past races and calendars stay, and you can separate them again."),
      pairs.length ? el("ul", { class: "list" }, pairs.map(p => {
        const go = el("button", { type: "button", class: "small" }, "Join");
        go.addEventListener("click", () => post(go, "/universe/join-track", () => ({ trackId: p.t.id, mainTrackId: p.m.id, layoutName: p.name }), () => "Tracks joined"));
        return el("li", {}, el("span", {}, p.t.name, el("span", { class: "muted" }, " · suggested: " + p.m.name + " (" + p.name + ")")), go);
      })) : null,
      el("div", { class: "form" }, field("Make", joining), field("a layout of", into), field("Layout name", joinName), join)) : null);
}

async function renderCalendars() {
  offseasonHeader("Calendars", "set next season's races and points. Last season's are filled in; a new series needs its own calendar.");
  let [suggested, universe] = await Promise.all([api("/offseason/suggested-calendars"), api("/universe")]);
  const hosts = new Set(universe.series.filter(s => s.hostSeriesId == null).map(s => s.id));   // classes race in their host's races
  const calendars = Object.fromEntries(suggested.series.filter(s => hosts.has(s.id)).map(s => [s.id, [...s.tracks]]));
  const lengths = Object.fromEntries(suggested.series.filter(s => hosts.has(s.id)).map(s => [s.id, [...s.lengths]]));
  const weekends = Object.fromEntries(suggested.series.filter(s => hosts.has(s.id)).map(s => [s.id, [...s.weekends]]));
  const guests = Object.fromEntries(suggested.series.filter(s => hosts.has(s.id)).map(s => [s.id, [...s.guests]]));
  const names = Object.fromEntries(suggested.series.filter(s => hosts.has(s.id)).map(s => [s.id, [...s.names]]));
  // 1.3: a series that changed what it races at the additions pause loses the races it can no longer run
  const trackOf = Object.fromEntries(universe.tracks.map(t => [t.id, t]));
  universe.series.filter(s => hosts.has(s.id)).forEach(s => {
    for (let i = calendars[s.id].length - 1; i >= 0; i--)
      if (!racesAt(s.discipline || "CAR", trackOf[calendars[s.id][i]]?.discipline || "CAR"))
        for (const part of [calendars, lengths, weekends, guests, names]) part[s.id].splice(i, 1);
  });
  const confirm = el("button", { type: "button" }, "Confirm calendars and run the offseason");
  confirm.addEventListener("click", () => act(confirm, async () => { view.tab = "standings"; refresh(await api("/offseason/calendars", { calendars, lengths, weekends, guests, names })); }));
  const nations = await nationalities();
  const box = el("div");
  show(box);
  const draw = () => fill(box, ...calendarEditor(orderedSeries(universe.pyramids, universe.series).filter(s => hosts.has(s.id)), universe.tracks, calendars, lengths, weekends, guests, names), el("div", { class: "actions" }, confirm),
    el("section", { class: "panel" }, trackEditor(universe.tracks, nations, false, next => { universe = next; draw(); })),   // renaming keeps the calendars as edited
    scoringPanel(universe, next => { universe = next; draw(); }),   // 1.3.1: after the new teams, so points can fit the grids
    addDriverPanel(universe, nations, next => { universe = next; draw(); }));
  draw();
}

// ------------------------------------------------------------------ building a universe

function buildOwnPanel() {
  const name = el("input", { id: "own-name", placeholder: "My universe", maxlength: 40 });
  const year = el("input", { id: "own-year", type: "number", min: 1900, max: 2500, value: new Date().getFullYear() });
  const go = el("button", { type: "button" }, "Build");
  go.addEventListener("click", () => act(go, async () => refresh(await api("/new-universe", { name: name.value.trim(), year: Number(year.value) }))));
  return el("section", { class: "panel" },
    el("h2", {}, "Build your own"),
    el("p", { class: "muted" }, "Design the pyramids, series, tracks and teams yourself. Drivers are generated for you."),
    el("div", { class: "form" }, el("label", { for: "own-name" }, "Save name", name), el("label", { for: "own-year" }, "First season", year), go));
}

const field = (label, input) => el("label", {}, label, input);
const numberInput = (value, attrs = {}) => el("input", { type: "number", value, ...attrs });
const options = (items, value = i => i.id, text = i => i.name) => items.map(i => el("option", { value: value(i) }, text(i)));
let nationalityList = null;
async function nationalities() {
  if (!nationalityList) nationalityList = await api("/nationalities");
  return nationalityList;
}

// 1.3: the user's own driver (setup once drivers exist, the additions and calendars pauses).
// Rating, prodigy and specialties are rolled like a generated driver of that age; they join as a free agent.
function addDriverPanel(universe, nations, onAdded) {
  if (!universe.canAddDrivers) return null;
  const [minAge, maxAge] = universe.driverAgeRange;
  const name = el("input", { maxlength: 60, placeholder: "Driver name" });
  const nation = el("select", {}, options(nations, n => n.code));
  const gender = el("select", {}, el("option", { value: "MALE" }, "Male"), el("option", { value: "FEMALE" }, "Female"));
  const age = numberInput(16, { min: minAge, max: maxAge });
  const add = el("button", { type: "button" }, "Add driver");
  add.addEventListener("click", () => act(add, async () => {
    const next = await api("/universe/add-driver", { name: name.value.trim(), nationality: nation.value, gender: gender.value, age: Number(age.value) });
    toast(next.addedDriver.name + " added as a free agent");
    name.value = "";
    onAdded(next);
  }));
  return el("section", { class: "panel" }, el("h2", {}, "Add a driver"),
    el("p", { class: "muted" }, "They join as a free agent for next season" + (universe.setup ? "" : " and can be signed in this offseason's market") +
      ". Ability is rolled like a generated driver of that age, so a young one is a rookie and an older one has the expected experience."),
    el("div", { class: "form" }, field("Name", name), field("Nationality", nation), field("Gender", gender), field("Age (" + minAge + "–" + maxAge + ")", age), add));
}

// A button that posts a form and redraws with the universe it returns
const submitTo = onChange => (label, path, body) => {
  const button = el("button", { type: "button" }, label);
  button.addEventListener("click", () => act(button, async () => { onChange(await api(path, body())); toast(label.replace(/^Add /, "") + " added"); }));
  return button;
};

// Scoring systems: in setup, and at the calendars pause once the new teams are in and the grids are known (1.3.1)
function scoringPanel(universe, onChange) {
  const submit = submitTo(onChange);
  const sName = el("input", { maxlength: 60, placeholder: "Standard" });
  const sPoints = el("input", { value: "20, 15, 12, 10, 8, 6, 4, 3, 2, 1" });
  const sPole = numberInput(0, { min: 0 });
  const sFast = numberInput(0, { min: 0 });
  const sCut = numberInput(10, { min: 0 });
  const sStage = el("input", { value: "", placeholder: "none, or e.g. 10, 9, 8, 7, 6, 5, 4, 3, 2, 1" });
  // Start from an existing system's values, and optionally switch series to the new one
  const sCopy = el("select", {}, el("option", { value: "" }, "Start blank"), options(universe.scoringSystems, s => s.id, s => "Copy " + s.name));
  sCopy.addEventListener("change", () => {
    const from = universe.scoringSystems.find(x => x.id === Number(sCopy.value));
    if (!from) return;
    sPoints.value = from.points.join(", "); sPole.value = from.pole; sFast.value = from.fastestLap; sCut.value = from.fastestLapCutoff;
    sStage.value = from.stagePoints.join(", ");
    switchBoxes.forEach(b => { b.box.checked = b.series.scoringSystemId === from.id; });
  });
  const switchBoxes = orderedSeries(universe.pyramids, universe.series).filter(x => x.hostSeriesId == null).map(   // classes follow their series
    x => ({ series: x, box: el("input", { type: "checkbox" }) }));
  const usedBy = id => universe.series.filter(x => x.scoringSystemId === id).map(x => x.name);
  return el("section", { class: "panel" }, el("h2", {}, "Scoring systems"),
    el("p", { class: "muted" }, "A scoring system never changes once made, so past races keep their points. To change a series' points, copy its system, edit the copy and tick the series that should switch to it from next season."),
    universe.setup ? null : scoringChoices(universe, onChange),
    el("ul", { class: "list" }, universe.scoringSystems.map(s => el("li", {}, el("span", {}, s.name, usedBy(s.id).length ? el("span", { class: "name" }, usedBy(s.id).join(", ")) : null),
      el("span", { class: "muted" }, s.points.join("-") + (s.pole ? " · pole +" + s.pole : "") + (s.fastestLap ? " · fastest lap +" + s.fastestLap + " (top " + s.fastestLapCutoff + ")" : "")
        + (s.stagePoints.length ? " · stages " + s.stagePoints.join("-") : ""))))),
    el("div", { class: "form" }, universe.scoringSystems.length ? field("Start from", sCopy) : null, field("Name", sName), field("Points by position", sPoints), field("Pole bonus", sPole), field("Fastest lap bonus", sFast), field("Fastest lap: top", sCut), field("Stage points", sStage),
      switchBoxes.length ? el("fieldset", { class: "checks" }, el("legend", {}, "Use it for"), switchBoxes.map(b => el("label", { class: "check" }, b.box, b.series.crumb))) : null,
      submit("Add scoring system", "/universe/scoring", () => ({ name: sName.value.trim(), points: sPoints.value.split(/[,\s]+/).filter(Boolean).map(Number),
        pole: Number(sPole.value), fastestLap: Number(sFast.value), fastestLapCutoff: Number(sCut.value),
        stagePoints: sStage.value.split(/[,\s]+/).filter(Boolean).map(Number),
        seriesIds: switchBoxes.filter(b => b.box.checked).map(b => b.series.id) }))));
}

// Each series' grid for the coming season and the scoring system it uses (classes follow their series)
function scoringChoices(universe, onChange) {
  const cars = s => s.teams * s.carsPerTeam;
  const rows = orderedSeries(universe.pyramids, universe.series).filter(s => s.hostSeriesId == null).map(s => {
    const classes = universe.series.filter(x => x.hostSeriesId === s.id);
    const grid = classes.length ? [s, ...classes].map(x => x.className + " " + cars(x)).join(", ") + " cars" : cars(s) + " cars";
    const system = el("select", { "aria-label": "Scoring for " + s.name }, options(universe.scoringSystems));
    system.value = s.scoringSystemId;
    system.addEventListener("change", () => act(system, async () => {
      try {
        onChange(await api("/universe/series-scoring", { seriesId: s.id, scoringSystemId: Number(system.value) }));
        toast(s.name + " scoring changed");
      } catch (e) { system.value = s.scoringSystemId; throw e; }
    }));
    return el("li", {}, el("span", {}, s.crumb, el("span", { class: "name" }, grid)), system);
  });
  return el("div", {}, el("h3", {}, "Next season's grids"), el("ul", { class: "list" }, rows), el("h3", {}, "Systems"));
}

// Forms for pyramids, series and tracks: in setup (with scoring systems) and at the offseason's additions pause
async function structurePanels(universe, onChange) {
  const nations = await nationalities();
  const submit = submitTo(onChange);
  const sortedPyramids = [...universe.pyramids].sort((a, b) => b.prestige - a.prestige);

  // Pyramids
  const pName = el("input", { maxlength: 60, placeholder: "Open Wheel" });
  const pPrestige = numberInput(universe.pyramids.length ? 0.8 : 1, { step: 0.01, min: 0.01, max: 1, disabled: universe.pyramids.length === 0 });
  const pyramids = el("section", { class: "panel" }, el("h2", {}, "Pyramids"),
    el("p", { class: "muted" }, "A ladder of series. The first pyramid has prestige 1; later ones sit below it. Prestige never changes."),
    el("ul", { class: "list" }, sortedPyramids.map(p => {
      // 1.3: a pyramid without series can be removed (the 1.0 pyramid last)
      const empty = !universe.series.some(s => s.pyramidId === p.id) && (p.prestige < 1 || universe.pyramids.length === 1);
      const remove = empty ? el("button", { type: "button", class: "small ghost", "aria-label": "Remove " + p.name }, "✕") : null;
      if (remove) remove.addEventListener("click", () => {
        if (!confirm("Remove " + p.name + "?")) return;
        act(remove, async () => { onChange(await api("/universe/remove-pyramid", { pyramidId: p.id })); toast(p.name + " removed"); });
      });
      return el("li", {}, el("span", {}, el("span", { class: "code" }, p.abbreviation), el("span", { class: "name" }, p.name)),
        el("span", { class: "actions" }, el("span", { class: "muted" }, "prestige " + p.prestige), remove));
    })),
    el("div", { class: "form" }, field("Name", pName), field("Prestige", pPrestige),
      submit("Add pyramid", "/universe/pyramid", () => ({ name: pName.value.trim(), prestige: Number(pPrestige.value) }))));

  // Series
  const rName = el("input", { maxlength: 60, placeholder: "Premier Series" });
  const rPyramid = el("select", {}, options(sortedPyramids));
  const rTier = numberInput(1, { min: 1 });
  const rCars = numberInput(2, { min: 1 });
  const rMin = numberInput(Math.max(8, universe.minTeamsFloor), { min: universe.minTeamsFloor });
  const rMax = numberInput(12, { min: 1 });
  const rScoring = el("select", {}, options(universe.scoringSystems));
  const [rKind, rValue, rLength] = lengthInputs("DISTANCE", 300000);
  const rStages = numberInput(1, { min: 1, max: 25 });
  const [rSpecCars, rSpecShare, rSpec] = specInputs(null);
  const rDiscipline = disciplineSelect(SERIES_DISCIPLINES, "CAR");
  const seriesPanel = el("section", { class: "panel" }, el("h2", {}, "Series"),
    el("p", { class: "muted" }, "Tier 1 is the top of its pyramid; each lower tier needs the one above it."),
    el("ul", { class: "list" }, orderedSeries(universe.pyramids, universe.series).map(s => {
      // During setup, before drivers, a series can be removed (with its teams)
      const remove = universe.canAddTeams ? el("button", { type: "button", class: "small ghost", "aria-label": "Remove " + s.name }, "✕") : null;
      if (remove) remove.addEventListener("click", () => {
        if (!confirm("Remove " + s.name + "?" + (s.teams ? " Its " + s.teams + (s.teams === 1 ? " team goes" : " teams go") + " too, and any organization left without a team." : ""))) return;
        act(remove, async () => { onChange(await api("/setup/remove-series", { seriesId: s.id })); toast(s.name + " removed"); });
      });
      return el("li", {},
        el("span", {}, el("span", { class: "tier" }, s.tier), " " + s.crumb),
        el("span", { class: "actions" }, el("span", { class: "muted" }, s.carsPerTeam + " cars · " + s.minTeams + "–" + s.maxTeams + " teams · " + s.teams + " so far · " + (s.driversPerCar > 1 ? s.driversPerCar + " drivers a car · " : "") + lengthText(s) + disciplineText(s.discipline) + (s.stages > 1 ? " · " + s.stages + " stages" : "") + (s.playoffs ? " · playoffs (" + s.playoffs.qualifiers + ")" : "") + specText(s) + (s.className ? " · class " + s.className + (s.hostSeriesId != null ? " (+" + s.paceOffsetPercent + "% lap time)" : "") : "")), remove));
    })),
    universe.pyramids.length && universe.scoringSystems.length
      ? el("div", { class: "form" }, field("Name", rName), field("Pyramid", rPyramid), field("Tier", rTier), field("Cars per team", rCars),
          field("Minimum teams", rMin), field("Maximum teams", rMax), field(universe.setup ? "Scoring" : "Scoring (can change with the calendars)", rScoring), field("Race length", rKind), field("Length", rValue), field("Stages (1 = none)", rStages), field("Races", rDiscipline), rSpecCars, rSpecShare,
          submit("Add series", "/universe/series", () => ({ discipline: rDiscipline.value, name: rName.value.trim(), pyramidId: Number(rPyramid.value), tier: Number(rTier.value), carsPerTeam: Number(rCars.value),
            minTeams: Number(rMin.value), maxTeams: Number(rMax.value), scoringSystemId: Number(rScoring.value), stages: Number(rStages.value), specPercent: rSpec(), ...rLength() })))
      : el("p", { class: "muted" }, "Add a pyramid and a scoring system first."),
    classForm(universe, submit));

  // Tracks
  const tName = el("input", { maxlength: 60, placeholder: "Lakeside Park" });
  const tCountry = el("select", {}, options(nations, n => n.code));
  const tType = el("select", {}, ["ROAD", "STREET", "OVAL"].map(t => el("option", { value: t }, t.toLowerCase())));
  const tLength = numberInput(4.5, { step: 0.001, min: 0.1 });
  const tKind = disciplineSelect(TRACK_DISCIPLINES, "CAR");
  const tracksPanel = el("section", { class: "panel" }, el("h2", {}, "Tracks"),
    el("div", { class: "cal" }, universe.tracks.map(t => el("div", { class: "cal-row" }, el("span", {}, flag(t.country), t.name, trackTag(t.type), disciplineTag(t.discipline)), el("span", { class: "muted" }, (t.lengthMetres / 1000).toFixed(3) + " km")))),
    el("p", { class: "muted" }, "Car series race on circuits, kart series on kart tracks, and motorbike series on motorbike tracks or circuits."),
    el("div", { class: "form", style: "margin-top:12px" }, field("Name", tName), field("Country", tCountry), field("Type", tType), field("Length (km)", tLength), field("Built for", tKind),
      submit("Add track", "/universe/track", () => ({ discipline: tKind.value, name: tName.value.trim(), country: tCountry.value, type: tType.value, lengthMetres: Math.round(Number(tLength.value) * 1000) }))),
    universe.canEditTracks ? trackEditor(universe.tracks, nations, true, next => {
      if (setupDraft)   // a removed track leaves the first season's draft, with its races' lengths, weeks, guests and names
        for (const id in setupDraft.calendars)
          for (let i = setupDraft.calendars[id].length - 1; i >= 0; i--)
            if (!next.tracks.some(x => x.id === setupDraft.calendars[id][i]))
              for (const part of Object.values(setupDraft)) if (Array.isArray(part[id])) part[id].splice(i, 1);
      onChange(next);
    }) : null,
    universe.canEditTracks ? layoutForms(universe.tracks, onChange) : null);

  return [editPanel(universe, onChange), pyramids, universe.setup ? scoringPanel(universe, onChange) : null, seriesPanel, tracksPanel];
}

// Playoff settings: [a fieldset, () => the format or null]. Rounds are written "races/through", e.g. "3/12, 3/8, 3/4".
function playoffInputs(current, preset) {
  const on = el("select", {}, el("option", { value: "" }, "No playoffs"), el("option", { value: "on" }, "Playoffs"));
  const qualifiers = numberInput(16, { min: 2 });
  const rounds = el("input", { placeholder: "3/12, 3/8, 3/4" });
  const finalRaces = numberInput(1, { min: 1 });
  const rule = el("select", {}, el("option", { value: "BEST_FINISHER" }, "Best finisher in the last race"), el("option", { value: "MOST_POINTS" }, "Most points in the final"));
  const win = numberInput(5, { min: 0 });
  const stageWin = numberInput(1, { min: 0 });
  const seed = el("input", { placeholder: "15, 10, 8, 7, 6, 5, 4, 3, 2, 1" });
  const applyFormat = f => {
    qualifiers.value = f.qualifiers; rounds.value = f.rounds.map(r => r.races + "/" + r.advancing).join(", ");
    finalRaces.value = f.finalRaces; rule.value = f.finalRule; win.value = f.winPoints; stageWin.value = f.stageWinPoints; seed.value = f.seedBonus.join(", ");
  };
  applyFormat(current || preset);
  const presetButton = el("button", { type: "button", class: "ghost" }, "NASCAR-style preset");
  presetButton.addEventListener("click", () => applyFormat(preset));
  const details = el("div", { class: "form", style: "grid-column:1/-1" }, field("Drivers in", qualifiers), field("Rounds (races/through)", rounds),
    field("Final races", finalRaces), field("Final decided by", rule), field("Playoff points per win", win), field("Per stage win", stageWin),
    field("Seed bonus by regular-season place", seed), presetButton);
  on.value = current ? "on" : "";
  details.hidden = !current;
  on.addEventListener("change", () => { details.hidden = !on.value; });
  const list = text => text.split(/[,\s]+/).filter(Boolean).map(Number);
  const get = () => on.value ? {
    qualifiers: Number(qualifiers.value), finalRaces: Number(finalRaces.value), finalRule: rule.value,
    rounds: rounds.value.split(",").map(t => t.trim()).filter(Boolean).map(t => { const [races, advancing] = t.split("/").map(Number); return { races, advancing }; }),
    winPoints: Number(win.value), stageWinPoints: Number(stageWin.value), seedBonus: list(seed.value) } : null;
  return [el("div", { style: "grid-column:1/-1;display:grid;gap:12px" }, field("Playoffs", on), details), get];
}

// A race length picker: [kind select, value input, () => { lengthKind, lengthValue in laps or metres }]
function lengthInputs(kind, value) {
  const kindSelect = el("select", {}, el("option", { value: "DISTANCE" }, "Distance (km)"), el("option", { value: "MILES" }, "Distance (miles)"), el("option", { value: "LAPS" }, "Laps"), el("option", { value: "TIME" }, "Time (hours)"));
  kindSelect.value = kind;
  const input = numberInput(lengthShown(kind, value), { min: 0.1, step: "any" });
  return [kindSelect, input, () => ({ lengthKind: kindSelect.value, lengthValue: lengthStored(kindSelect.value, Number(input.value)) })];
}
// Race lengths are stored in laps, metres (km and miles alike) or minutes, and entered in laps, km, miles or hours
const METRES_PER_MILE = 1609.344;
const lengthShown = (kind, value) => kind === "LAPS" ? value : kind === "TIME" ? value / 60 : kind === "MILES" ? Math.round(value / METRES_PER_MILE * 100) / 100 : value / 1000;
const lengthStored = (kind, n) => kind === "LAPS" ? Math.round(n) : kind === "TIME" ? Math.round(n * 60) : kind === "MILES" ? Math.round(n * METRES_PER_MILE) : Math.round(n * 1000);
const lengthText = s => s.lengthKind === "LAPS" ? s.lengthValue + " laps" : s.lengthKind === "TIME" ? (s.lengthValue / 60) + (s.lengthValue === 60 ? " hour" : " hours")
  : s.lengthKind === "MILES" ? lengthShown("MILES", s.lengthValue) + (s.lengthValue === 1609 ? " mile" : " miles") : s.lengthValue / 1000 + " km";

// Adding a class to a series: its own teams and championship, racing in the series' races
// Spec series: [cars field, team share field, () => specPercent or null]. Every team races the same car;
// the share is how much of each team's own strength still shows (near 0 for a junior series like F2).
function specInputs(current) {
  const cars = el("select", {}, el("option", { value: "" }, "Teams build their own"), el("option", { value: "spec" }, "Spec (same car for all)"));
  const share = numberInput(current ?? 25, { min: 0, max: 100, step: 1 });
  const shareField = field("Team difference kept (%)", share);
  cars.value = current == null ? "" : "spec";
  const sync = () => { shareField.hidden = !cars.value; };
  cars.addEventListener("change", sync);
  sync();
  return [field("Cars", cars), shareField, () => cars.value ? Math.max(0, Math.min(100, Math.round(Number(share.value)))) : null];
}
const specText = s => s.specPercent != null ? " · spec (" + s.specPercent + "% team)" : "";
const specTag = s => s && s.specPercent != null ? el("span", { class: "badge", title: "Spec series: every team races the same car" }, "Spec") : null;

function classForm(universe, submit) {
  const hosts = orderedSeries(universe.pyramids, universe.series).filter(s => s.hostSeriesId == null && !s.playoffs);
  if (!hosts.length) return null;
  const host = el("select", {}, options(hosts, s => s.id, s => s.crumb));
  const hostClass = el("input", { maxlength: 30, placeholder: "Hypercar" });
  const hostClassLabel = field("Its current cars' class", hostClass);
  const name = el("input", { maxlength: 30, placeholder: "LMGT3" });
  const cars = numberInput(2, { min: 1 });
  const min = numberInput(Math.max(8, universe.minTeamsFloor), { min: universe.minTeamsFloor });
  const max = numberInput(12, { min: 1 });
  const pace = numberInput(10, { min: 0, max: 99, step: 0.1 });
  const [specCars, specShare, spec] = specInputs(null);
  const sync = () => { hostClassLabel.hidden = !!hosts.find(s => s.id === Number(host.value))?.className; };
  host.addEventListener("change", sync);
  sync();
  return el("div", {}, el("h3", {}, "Add a class"),
    el("p", { class: "muted" }, "A class races in its series' races with its own teams and title, like Hypercar and LMGT3 in one endurance race. It follows the series' calendar, race lengths, scoring and stages. Pace: how much slower its laps are."),
    el("div", { class: "form" }, field("Series", host), hostClassLabel, field("New class", name), field("Cars per team", cars),
      field("Minimum teams", min), field("Maximum teams", max), field("Lap time slower by (%)", pace), specCars, specShare,
      submit("Add class", "/universe/class", () => ({ hostSeriesId: Number(host.value), hostClassName: hostClass.value.trim() || null, className: name.value.trim(),
        carsPerTeam: Number(cars.value), minTeams: Number(min.value), maxTeams: Number(max.value), paceOffsetPercent: Number(pace.value), specPercent: spec() }))));
}

// Renaming anything, and changing a series' settings, from next season on
function editPanel(universe, onChange) {
  const ordered = orderedSeries(universe.pyramids, universe.series);
  const crumbOf = Object.fromEntries(ordered.map(s => [s.id, s.crumb]));
  const kinds = {
    series: ordered.map(s => ({ id: s.id, name: s.crumb })),
    team: universe.teams.map(t => ({ id: t.id, name: t.name + " · " + crumbOf[t.seriesId] })).sort((a, b) => a.name.localeCompare(b.name)),
    organization: [...universe.organizations].sort((a, b) => a.name.localeCompare(b.name)),
    pyramid: universe.pyramids,
    class: ordered.filter(s => s.className).map(s => ({ id: s.id, name: s.crumb + " (class " + s.className + ")" })),
  };
  const kind = el("select", {}, [["series", "A series"], ["team", "A team"], ["organization", "An organization"], ["pyramid", "A pyramid"], ...(kinds.class.length ? [["class", "A class"]] : [])].map(([v, t]) => el("option", { value: v }, t)));
  const item = el("select", {});
  const newName = el("input", { maxlength: 60, placeholder: "New name" });
  const fillItems = () => fill(item, ...options(kinds[kind.value]));
  kind.addEventListener("change", fillItems);
  fillItems();
  const rename = el("button", { type: "button" }, "Rename");
  rename.addEventListener("click", () => act(rename, async () => {
    onChange(await api("/universe/rename", { kind: kind.value, id: Number(item.value), name: newName.value.trim() }));
    toast("Renamed");
  }));

  // Series settings
  const which = el("select", {}, options(ordered, s => s.id, s => s.crumb));
  const settings = el("div", { class: "form" });
  const drawSettings = () => {
    const s = universe.series.find(x => x.id === Number(which.value));
    if (!s) return fill(settings);
    if (s.hostSeriesId != null) {   // a class: its own cars and teams and pace; the rest follows its series
      const cars = numberInput(s.carsPerTeam, { min: 1 });
      const min = numberInput(s.minTeams, { min: universe.minTeamsFloor });
      const max = numberInput(s.maxTeams, { min: 1 });
      const pace = numberInput(s.paceOffsetPercent, { min: 0, max: 99, step: 0.1 });
      const crew = numberInput(s.driversPerCar, { min: 1, max: 3 });
      const [specCars, specShare, spec] = specInputs(s.specPercent);
      const save = el("button", { type: "button" }, "Save changes");
      save.addEventListener("click", () => {
        if (!universe.setup && Number(cars.value) * Number(crew.value) < s.carsPerTeam * s.driversPerCar
            && !confirm("Cut " + s.name + " to " + Number(cars.value) * Number(crew.value) + " seats per team? Each team keeps its best drivers; the others lose their seats and join the market.")) return;
        act(save, async () => {
          onChange(await api("/universe/edit-series", { seriesId: s.id, carsPerTeam: Number(cars.value), minTeams: Number(min.value), maxTeams: Number(max.value),
            scoringSystemId: s.scoringSystemId, lengthKind: s.lengthKind, lengthValue: s.lengthValue, paceOffsetPercent: Number(pace.value), driversPerCar: Number(crew.value), specPercent: spec() }));
          toast(s.name + " updated");
        });
      });
      return fill(settings, el("p", { class: "muted", style: "grid-column:1/-1" }, "A class: its calendar, race lengths, scoring and stages follow its series."),
        field("Cars per team", cars), field("Drivers per car", crew), field("Minimum teams", min), field("Maximum teams", max), field("Lap time slower by (%)", pace), specCars, specShare, save);
    }
    const cars = numberInput(s.carsPerTeam, { min: 1 });
    const min = numberInput(s.minTeams, { min: universe.minTeamsFloor });
    const max = numberInput(s.maxTeams, { min: 1 });
    const scoringSelect = el("select", {}, options(universe.scoringSystems));
    scoringSelect.value = s.scoringSystemId;
    const [kindSelect, value, length] = lengthInputs(s.lengthKind, s.lengthValue);
    const stages = numberInput(s.stages, { min: 1, max: 25 });
    const crew = numberInput(s.driversPerCar, { min: 1, max: 3 });
    const [playoffFields, playoffs] = playoffInputs(s.playoffs, universe.playoffPreset);
    const [specCars, specShare, spec] = specInputs(s.specPercent);
    const races = disciplineSelect(SERIES_DISCIPLINES, s.discipline);
    const save = el("button", { type: "button" }, "Save changes");
    save.addEventListener("click", () => {
      if (!universe.setup && Number(cars.value) * Number(crew.value) < s.carsPerTeam * s.driversPerCar
          && !confirm("Cut " + s.name + " to " + Number(cars.value) * Number(crew.value) + " seats per team? Each team keeps its best drivers; the others lose their seats and join the market.")) return;
      act(save, async () => {
        onChange(await api("/universe/edit-series", { seriesId: s.id, discipline: races.value, carsPerTeam: Number(cars.value), minTeams: Number(min.value), maxTeams: Number(max.value),
          scoringSystemId: Number(scoringSelect.value), stages: Number(stages.value), driversPerCar: Number(crew.value), playoffs: playoffs(), specPercent: spec(), ...length() }));
        toast(s.name + " updated");
      });
    });
    fill(settings, field("Cars per team", cars), field("Minimum teams", min), field("Maximum teams", max), universe.setup ? field("Scoring", scoringSelect) : null,   // 1.3.1: with the calendars in the offseason
     
      field("Race length", kindSelect), field("Length", value), field("Stages (1 = none)", stages), field("Drivers per car", crew), field("Races", races), specCars, specShare, playoffFields, save);
  };
  which.addEventListener("change", drawSettings);
  drawSettings();

  return el("section", { class: "panel" }, el("h2", {}, "Change names and settings"),
    el("p", { class: "muted" }, universe.setup ? "Rename anything, or change a series' settings." :
      "Changes apply from next season. History keeps the names used at the time. A higher minimum brings new teams; a lower maximum never removes any."),
    el("h3", {}, "Rename"),
    el("div", { class: "form" }, field("What", kind), field("Which", item), field("New name", newName), rename),
    ordered.length ? el("h3", {}, "Series settings") : null,
    ordered.length ? el("div", { class: "form" }, field("Series", which)) : null,
    settings);
}

// The first season's calendars as built so far, kept while the setup page redraws (e.g. after adding a track)
let setupDraft = null;

async function renderSetup(universe) {
  universe = universe || await api("/universe");
  const rerender = next => { fill(app); renderSetup(next); refreshHeaderOnly(); };
  const nations = await nationalities();
  show(el("h1", {}, "Build your universe"),
    el("p", { class: "sub" }, "Lay out the pyramids and series, add tracks and teams, then generate the drivers. Series and teams can be removed until the drivers are generated; other additions are permanent, so take a moment over each one."));
  if (universe.drivers === 0) show(...await structurePanels(universe, rerender));
  else show((await structurePanels(universe, rerender)).at(-1));   // the universe is fixed, but tracks can still be added

  // Teams
  if (universe.series.length) {
    const ordered = orderedSeries(universe.pyramids, universe.series);
    const tName = el("input", { maxlength: 60, placeholder: "Team name" });
    const tSeries = el("select", {}, ordered.map(s => el("option", { value: s.id }, s.crumb + " (" + s.teams + "/" + s.maxTeams + ")")));
    const tNation = el("select", {}, options(nations, n => n.code));
    const tOwner = el("select", {}, el("option", { value: "" }, "A new organization…"), options(universe.organizations));
    const tOrg = el("input", { maxlength: 60, placeholder: "Organization name" });
    const orgLabel = field("New organization", tOrg);
    tOwner.addEventListener("change", () => { orgLabel.hidden = tOwner.value !== ""; });
    const add = el("button", { type: "button" }, "Add team");
    add.addEventListener("click", () => act(add, async () => {
      const body = { seriesId: Number(tSeries.value), name: tName.value.trim(), nationality: tNation.value };
      if (tOwner.value === "") body.organizationName = tOrg.value.trim();
      else body.organizationId = Number(tOwner.value);
      rerender(await api("/setup/team", body));
      toast("Team added");
    }));
    const teamsBySeries = ordered.map(s => el("div", {}, el("p", { class: "crumb", style: "margin-top:10px" }, s.crumb + " · " + s.teams + " of " + s.minTeams + "–" + s.maxTeams + " teams"),
      el("div", { class: "cal" }, universe.teams.filter(t => t.seriesId === s.id).map(t => {
        const owner = universe.organizations.find(o => o.id === t.organizationId);
        const onlyTeam = universe.teams.filter(x => x.organizationId === t.organizationId).length === 1;
        const remove = universe.canAddTeams ? el("button", { type: "button", class: "small ghost", "aria-label": "Remove " + t.name }, "✕") : null;
        if (remove) remove.addEventListener("click", () => {
          if (!confirm("Remove " + t.name + "?" + (onlyTeam && owner ? " Its organization, " + owner.name + ", has no other team and goes too." : ""))) return;
          act(remove, async () => { rerender(await api("/setup/remove-team", { teamId: t.id })); toast(t.name + " removed"); });
        });
        return el("div", { class: "cal-row" }, el("span", {}, flag(t.nationality), t.name, el("span", { class: "name" }, owner?.name || "")), remove);
      }))));
    // 1.3: copying a team into other series (same name, nationality and organization; its own rolled rating and car)
    let copyForm = null;
    if (universe.canAddTeams && universe.teams.length) {
      const sortedTeams = [...universe.teams].sort((a, b) => a.name.localeCompare(b.name) || a.seriesId - b.seriesId);
      const crumbOf = Object.fromEntries(ordered.map(s => [s.id, s.crumb]));
      const source = el("select", { "aria-label": "Team to copy" }, sortedTeams.map(t => el("option", { value: t.id }, t.name + " (" + (crumbOf[t.seriesId] || "") + ")")));
      const boxes = el("div", { class: "checks", style: "grid-column:1/-1;display:flex;flex-wrap:wrap;gap:6px 16px" });
      const drawBoxes = () => {
        const team = universe.teams.find(t => t.id === Number(source.value));
        const sameName = new Set(universe.teams.filter(t => t.name === team.name && t.organizationId === team.organizationId).map(t => t.seriesId));
        fill(boxes, ordered.filter(s => !sameName.has(s.id)).map(s => {
          const box = el("input", { type: "checkbox", value: s.id, disabled: s.teams >= s.maxTeams });
          return el("label", { class: "check" }, box, s.crumb + (s.teams >= s.maxTeams ? " (full)" : ""));
        }));
      };
      source.addEventListener("change", drawBoxes);
      drawBoxes();
      const copy = el("button", { type: "button" }, "Copy team");
      copy.addEventListener("click", () => act(copy, async () => {
        const seriesIds = [...boxes.querySelectorAll("input:checked")].map(b => Number(b.value));
        if (!seriesIds.length) throw new Error("Tick at least one series");
        rerender(await api("/setup/copy-team", { teamId: Number(source.value), seriesIds }));
        toast("Team copied to " + seriesIds.length + (seriesIds.length === 1 ? " series" : " series"));
      }));
      copyForm = el("div", { style: "margin-top:14px" }, el("h3", {}, "Copy a team to other series"),
        el("p", { class: "muted" }, "Same name, nationality and organization, like Penske in IndyCar, NASCAR and IMSA. Each copy gets its own rolled rating and car."),
        el("div", { class: "form" }, field("Team", source), boxes, copy));
    }
    // 1.3: random teams (rolled name, nationality and a new organization each), up to the series' free places
    let randomForm = null;
    const roomy = ordered.filter(s => s.teams < s.maxTeams);
    if (universe.canAddTeams && roomy.length) {
      const rSeries = el("select", { "aria-label": "Series for random teams" }, roomy.map(s => el("option", { value: s.id }, s.crumb + " (" + s.teams + "/" + s.maxTeams + ")")));
      const room = () => { const s = roomy.find(x => x.id === Number(rSeries.value)); return s.maxTeams - s.teams; };
      const rCount = numberInput(Math.max(1, Math.min(room(), roomy[0].minTeams - roomy[0].teams)), { min: 1, max: room() });
      rSeries.addEventListener("change", () => { rCount.max = room(); if (Number(rCount.value) > room()) rCount.value = room(); });
      const make = el("button", { type: "button" }, "Add random teams");
      make.addEventListener("click", () => act(make, async () => {
        const count = Number(rCount.value);
        rerender(await api("/setup/random-teams", { seriesId: Number(rSeries.value), count }));
        toast(count + (count === 1 ? " random team" : " random teams") + " added");
      }));
      randomForm = el("div", { style: "margin-top:14px" }, el("h3", {}, "Add random teams"),
        el("p", { class: "muted" }, "Each gets a random nationality, a name from it and its own new organization. You can remove any you don't like."),
        el("div", { class: "form" }, field("Series", rSeries), field("How many", rCount), make));
    }
    show(el("section", { class: "panel" }, el("h2", {}, "Teams"),
      el("p", { class: "muted" }, "Each series needs at least its minimum. Ratings and car strengths are rolled; a new organization gets a rolled management style and starting money."),
      teamsBySeries,
      universe.canAddTeams ? el("div", { class: "form", style: "margin-top:14px" }, field("Team name", tName), field("Series", tSeries), field("Nationality", tNation), field("Owner", tOwner), orgLabel, add) : null,
      randomForm,
      copyForm));
  }

  // Drivers
  const generate = el("button", { type: "button", disabled: !universe.canGenerateDrivers }, "Generate drivers and fill the grids");
  generate.addEventListener("click", () => act(generate, async () => {
    if (!confirm("Generate the drivers? After this, the universe's structure and teams are fixed until the first offseason.")) return;
    rerender(await api("/setup/generate-drivers", {}));
  }));
  show(el("section", { class: "panel flag" }, el("h2", {}, "Drivers"),
    universe.drivers ? el("p", {}, universe.drivers + " drivers generated; every race seat and reserve place the market could fill is signed.")
      : el("p", { class: "muted" }, universe.canGenerateDrivers ? "Ready: enough drivers for every seat, reserve place and a few spare, signed by the market."
          : "Every series needs its minimum number of teams, and the universe needs at least one track."),
    universe.drivers ? null : generate));
  const addOne = addDriverPanel(universe, nations, rerender);
  if (addOne) show(addOne);

  // Calendars and the start
  if (universe.canStart) {
    setupDraft = setupDraft || { calendars: {}, lengths: {}, weekends: {}, guests: {}, names: {} };
    const { calendars, lengths, weekends, guests, names } = setupDraft;
    universe.series.filter(s => s.hostSeriesId == null).forEach(s => { if (!calendars[s.id]) calendars[s.id] = []; });
    const start = el("button", { type: "button" }, "Lights out: start the first season");
    start.addEventListener("click", () => act(start, async () => { const next = await api("/setup/start", { calendars, lengths, weekends, guests, names }); setupDraft = null; refresh(next); }));
    show(el("h2", { style: "margin-top:24px" }, "First season calendars"),
      ...calendarEditor(orderedSeries(universe.pyramids, universe.series).filter(s => s.hostSeriesId == null), universe.tracks, calendars, lengths, weekends, guests, names), el("div", { class: "actions" }, start));
  }
}

async function refreshHeaderOnly() {
  try { state = await api("/state"); } catch (e) { /* keep the old header */ }
}

function renderStuck() {
  const go = el("button", { type: "button" }, "Continue the offseason");
  go.addEventListener("click", () => act(go, async () => refresh(await api("/offseason/advance", {}))));
  show(el("h1", {}, "Offseason"), el("section", { class: "panel" }, el("p", {}, "The offseason is part-way through a step."), go));
}

// ------------------------------------------------------------------ charts

const SVG = "http://www.w3.org/2000/svg";
const svgEl = (tag, attrs = {}, ...children) => {
  const node = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  for (const c of children) node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  return node;
};
function niceTicks(min, max, count = 4) {
  const span = max - min || 1;
  const step = Math.pow(10, Math.floor(Math.log10(span / count)));
  const unit = [1, 2, 2.5, 5, 10].map(m => m * step).find(s => span / s <= count + 1) || step * 10;
  const ticks = [];
  for (let v = Math.floor(min / unit) * unit; v <= max + 1e-9; v += unit) ticks.push(Math.round(v * 1000) / 1000);
  return ticks;
}

// A line chart: labels along x, one line per series (colour slot fixed per series),
// recessive grid, an optional zero line and dashed reference line, and a crosshair
// tooltip. A legend appears for two or more lines; one line is named by its title.
function lineChart({ labels, series, format = v => v, zero = false, reference = null, height = 240 }) {
  const width = 760, left = 52, right = 16, top = 12, bottom = 26;
  const values = series.flatMap(s => s.values).concat(zero ? [0] : []).concat(reference ? [reference.value] : []);
  let min = Math.min(...values), max = Math.max(...values);
  if (min === max) { min -= 1; max += 1; }
  const ticks = niceTicks(min, max);
  min = Math.min(min, ticks[0]); max = Math.max(max, ticks[ticks.length - 1]);
  const x = i => left + (labels.length === 1 ? (width - left - right) / 2 : i * (width - left - right) / (labels.length - 1));
  const y = v => top + (max - v) * (height - top - bottom) / (max - min);
  const svg = svgEl("svg", { viewBox: `0 0 ${width} ${height}`, role: "img", "aria-label": series.map(s => s.name).join(", ") });
  const grid = svgEl("g", { class: "grid" }), axis = svgEl("g", { class: "axis" });
  for (const t of ticks) {
    grid.append(svgEl("line", { x1: left, x2: width - right, y1: y(t), y2: y(t) }));
    axis.append(svgEl("text", { x: left - 8, y: y(t) + 4, "text-anchor": "end" }, format(t)));
  }
  const every = Math.max(1, Math.ceil(labels.length / 8));
  labels.forEach((l, i) => { if (i % every === 0 || i === labels.length - 1) axis.append(svgEl("text", { x: x(i), y: height - 6, "text-anchor": "middle" }, l.split(" ")[0])); });
  svg.append(grid, axis);
  if (zero && min < 0) svg.append(svgEl("line", { class: "zero", x1: left, x2: width - right, y1: y(0), y2: y(0) }));
  if (reference) {
    svg.append(svgEl("line", { class: "ref", x1: left, x2: width - right, y1: y(reference.value), y2: y(reference.value) }),
      svgEl("text", { class: "ref-label", x: width - right, y: y(reference.value) - 6, "text-anchor": "end" }, reference.label));
  }
  const lines = svgEl("g", { class: "series" });
  series.forEach((s, n) => lines.append(svgEl("path", { d: s.values.map((v, i) => (i ? "L" : "M") + x(i).toFixed(1) + " " + y(v).toFixed(1)).join(" "), stroke: `var(--series-${n + 1})` })));
  svg.append(lines);
  // Hover: crosshair, dots and a tooltip for the nearest label
  const cross = svgEl("line", { class: "cross", y1: top, y2: height - bottom, visibility: "hidden" });
  const dots = series.map((s, n) => svgEl("circle", { class: "dot", r: 5, fill: `var(--series-${n + 1})`, visibility: "hidden" }));
  svg.append(cross, ...dots);
  const tip = el("div", { class: "tip", hidden: true });
  const wrap = el("div", { class: "chart" }, svg, tip);
  const hit = svgEl("rect", { x: left, y: top, width: width - left - right, height: height - top - bottom, fill: "transparent" });
  svg.append(hit);
  const showAt = event => {
    const box = svg.getBoundingClientRect();
    const px = (event.clientX - box.left) * width / box.width;
    const i = Math.max(0, Math.min(labels.length - 1, Math.round(labels.length === 1 ? 0 : (px - left) / ((width - left - right) / (labels.length - 1)))));
    cross.setAttribute("x1", x(i)); cross.setAttribute("x2", x(i)); cross.setAttribute("visibility", "visible");
    dots.forEach((d, n) => { d.setAttribute("cx", x(i)); d.setAttribute("cy", y(series[n].values[i])); d.setAttribute("visibility", "visible"); });
    const order = series.map((s, n) => ({ s, n })).sort((a, b) => b.s.values[i] - a.s.values[i]);
    fill(tip, el("b", {}, labels[i]), ...order.map(({ s, n }) => el("div", {},
      el("span", {}, series.length > 1 ? el("i", { style: `display:inline-block;width:10px;height:3px;border-radius:2px;margin-right:6px;vertical-align:middle;background:var(--series-${n + 1})` }) : null, s.name),
      el("span", {}, format(s.values[i])))));
    tip.hidden = false;
    const tipX = x(i) * box.width / width;
    tip.style.left = Math.min(box.width - tip.offsetWidth, Math.max(0, tipX + 12)) + "px";
    tip.style.top = "4px";
  };
  hit.addEventListener("mousemove", showAt);
  hit.addEventListener("mouseleave", () => { tip.hidden = true; cross.setAttribute("visibility", "hidden"); dots.forEach(d => d.setAttribute("visibility", "hidden")); });
  const legend = series.length > 1 ? el("div", { class: "legend" }, series.map((s, n) => el("span", {}, el("i", { style: `background:var(--series-${n + 1})` }), s.name))) : null;
  return el("div", {}, wrap, legend);
}

// Points after each race for the season's top five, if two or more races have run
async function pointsChart(seriesId, year) {
  const data = await api("/points-progression?series=" + seriesId + "&year=" + year);
  if (data.races.length < 2 || data.lines.length < 2) return null;
  return el("div", {}, el("h2", { style: "margin-top:4px" }, "Title fight"),
    lineChart({ labels: data.races, series: data.lines.map(l => ({ name: l.code + " " + l.name, values: l.points })), format: v => v + " pts" }));
}

const moneyText = v => { const a = Math.abs(v); return (v < 0 ? "−" : "") + "$" + (a >= 1e6 ? (a / 1e6).toFixed(1) + "M" : a >= 1e3 ? Math.round(a / 1e3) + "k" : a); };

// ------------------------------------------------------------------ browsing

const ordinal = n => n + (n % 100 >= 11 && n % 100 <= 13 ? "th" : ["th", "st", "nd", "rd"][n % 10] || "th");
const stat = (label, value) => el("div", { class: "stat" }, el("b", {}, value), el("span", {}, label));
const fact = (label, value) => value === null || value === undefined || value === "" ? null : el("span", {}, label + " ", el("b", {}, value));

async function renderDrivers() {
  const filters = [["all", "Active"], ["racing", "Racing"], ["reserve", "Reserves"], ["academy", "Academy"], ["free", "Free agents"], ["retired", "Retired"]];
  view.driverFilter = view.driverFilter || "all";
  const search = el("input", { type: "search", placeholder: "Search by name or code", "aria-label": "Search drivers", value: view.driverSearch || "" });
  const tabs = el("div", { class: "tabs" });
  const body = el("div", {});
  const load = async () => {
    fill(tabs, ...filters.map(([key, label]) => {
      const b = el("button", { type: "button", "aria-selected": String(view.driverFilter === key) }, label);
      b.addEventListener("click", () => { view.driverFilter = key; load(); });
      return b;
    }));
    const rows = await api("/drivers?filter=" + view.driverFilter + "&q=" + encodeURIComponent(search.value));
    fill(body, el("p", { class: "muted" }, rows.length + (rows.length === 1 ? " driver" : " drivers")),
      table([{ label: "No.", number: true, up: true }, { label: "Driver" }, { label: "Age", num: true }, { label: "Seat" }, { label: "Academy" }, { label: "Wins", num: true }, { label: "Titles", num: true }],
        rows.map(d => el("tr", {},
          el("td", d.number == null ? {} : { "data-sort": d.number }, plate(d.number)),
          el("td", {}, flag(d.nationality), driverA(d.id, el("span", { class: "code" }, d.code), el("span", { class: "name" }, d.name))),
          el("td", { class: "num" }, d.age),
          el("td", { class: "muted" }, d.team ? teamA(d.teamId, d.team) : d.role, d.series ? " · " + d.series : ""),
          el("td", { class: "muted" }, d.academy || ""),
          el("td", { class: "num" }, d.wins), el("td", { class: "num pts" }, d.titles || ""))), { sort: true, key: "drivers" }));
  };
  let timer;
  search.addEventListener("input", () => { view.driverSearch = search.value; clearTimeout(timer); timer = setTimeout(load, 200); });
  show(el("h1", {}, "Drivers"), el("section", { class: "panel" }, el("div", { class: "actions", style: "margin-bottom:10px" }, search), tabs, body));
  await load();
}

async function renderDriver(id) {
  const d = await api("/driver?id=" + id);
  const s = d.stats;
  show(
    el("p", { class: "crumb" }, link("#/drivers", "Drivers")),
    el("h1", {}, flag(d.nationality), d.name, " ", d.number ? plate(d.number) : null),
    el("p", { class: "facts" },
      fact("Code", d.code), fact("Nationality", d.nationalityName), fact(d.retired ? "Retired at" : "Age", d.age), fact("Born", d.born), fact("Debut", link("#/class/" + d.debut, d.debut)),
      fact("Retired", d.retired)),
    el("p", { class: "facts" },
      d.raceTeam ? el("span", {}, "Races for ", teamChip(d.raceTeam)) : (d.retired ? null : el("span", {}, el("b", {}, "Free agent"))),
      d.reserveTeam ? el("span", {}, "Reserve for ", teamChip(d.reserveTeam)) : null,
      d.enduranceTeam ? el("span", {}, "Endurance with ", teamChip(d.enduranceTeam)) : null,
      d.academy ? el("span", {}, "Academy: ", orgA(d.academy.id, d.academy.name)) : null),
    d.inducted ? el("p", { class: "facts" }, el("span", { class: "tag purple" }, "Hall of Fame"), link("#/fame", "Inducted " + d.retired)) : null,
    el("div", { class: "stats" }, stat("Titles", s.titles), stat("Wins", s.wins), stat("Podiums", s.podiums), stat("Poles", s.poles),
      stat("Fastest laps", s.fastestLaps), s.stageWins ? stat("Stage wins", s.stageWins) : null, stat("Starts", s.starts), stat("Points", s.points),
      stat("Hall of Fame pts", el("span", { class: d.hallOfFamePoints >= d.hallOfFameThreshold ? "time-purple" : "" }, d.hallOfFamePoints + " / " + d.hallOfFameThreshold))),
    el("section", { class: "panel" }, el("h2", {}, "Seasons"),
      d.seasons.length ? table([{ label: "Year" }, { label: "Series" }, { label: "Team" }, { label: "Races", num: true }, { label: "Wins", num: true }, { label: "Pts", num: true }, { label: "Pos", num: true, up: true }],
        [...d.seasons].reverse().map(r => el("tr", { class: posClass(r.position) },
          el("td", {}, r.year), el("td", {}, r.final ? link("#/table/" + r.seriesId + "/" + r.year, r.series) : r.series),
          el("td", {}, ...r.teams.map(teamChip)), el("td", { class: "num" }, r.races), el("td", { class: "num" }, r.wins), el("td", { class: "num pts" }, r.points),
          el("td", { class: "num" }, r.final ? (r.position ?? "–") : "live"))), { sort: true })
        : el("p", { class: "muted" }, "No races yet.")),
    el("section", { class: "panel" }, el("h2", {}, "Contracts"),
      d.contracts.length ? table([{ label: "Type" }, { label: "Team" }, { label: "From" }, { label: "To" }, { label: "Salary", num: true }, { label: "" }],
        [...d.contracts].reverse().map(c => el("tr", {}, el("td", {}, c.type), el("td", {}, teamChip(c.team)), el("td", {}, c.from), el("td", {}, c.to),
          el("td", { class: "num" }, money(c.salary)),
          el("td", { class: "muted" }, [c.payDriver ? "pay driver" : null, c.releaseClause ? "release clause" : null, c.subsidizedBy ? "subsidized by " + c.subsidizedBy : null].filter(Boolean).join(" · ")))))
        : el("p", { class: "muted" }, "No contracts yet.")),
    d.headToHeads.length ? el("section", { class: "panel" }, el("h2", {}, "Against teammates"),
      el("p", { class: "muted" }, "Qualifying, race finishes and points when both started for the same team (" + d.name.split(" ").slice(-1)[0] + " first)."),
      table([{ label: "Teammate" }, { label: "Team" }, { label: "Years" }, { label: "Races", num: true }, { label: "Qualifying", num: true }, { label: "Races ahead", num: true }, { label: "Points", num: true }],
        d.headToHeads.map(h => el("tr", {}, el("td", {}, driverChip(h.teammate)), el("td", {}, teamChip(h.team)), el("td", {}, h.years), el("td", { class: "num" }, h.races),
          el("td", { class: "num" }, h.qualifying), el("td", { class: "num pts" + (h.won ? " " : "") }, h.race), el("td", { class: "num" }, h.points))))) : null,
    d.rivals.length ? el("section", { class: "panel" }, el("h2", {}, "Rivals"),
      el("ul", { class: "list" }, d.rivals.map(r => el("li", {}, el("span", {}, driverChip(r.rival), r.teammates ? el("span", { class: "tag road" }, "teammates") : null),
        el("span", { class: "muted" }, r.closeFights + " close fights" + (r.titleFights.length ? " · title fights: " + r.titleFights.join(", ") : "")))))) : null,
    d.academies.length ? el("section", { class: "panel" }, el("h2", {}, "Academies"),
      table([{ label: "Organization" }, { label: "Joined" }, { label: "Left" }],
        d.academies.map(a => el("tr", {}, el("td", {}, orgA(a.organization.id, a.organization.name)), el("td", {}, a.joined), el("td", {}, a.left))))) : null);
}

async function renderTeams() {
  const teams = await api("/teams");
  const active = teams.filter(t => t.active);
  const folded = teams.filter(t => !t.active);
  const sections = orderedSeries(state.pyramids, state.series).map(s => {
    const list = active.filter(t => t.seriesId === s.id);
    return el("section", { class: "panel" }, el("p", { class: "crumb" }, s.crumb), el("h2", {}, s.name, el("span", { class: "badge" }, list.length + " teams")),
      list.length ? table([{ label: "Team" }, { label: "Organization" }, { label: "Since", num: true, up: true }], list.map(t => el("tr", {}, el("td", {}, flag(t.nationality), teamA(t.id, t.name)),
        el("td", {}, orgA(t.organization.id, t.organization.name)), el("td", { class: "num" }, t.years.slice(0, -1)))), { sort: true }) : null);
  });
  show(el("h1", {}, "Teams"), el("p", { class: "sub" }, link("#/orgs", "All organizations and their money →")), ...sections,
    folded.length ? el("section", { class: "panel" }, el("h2", {}, "Folded"),
      el("div", { class: "cal" }, folded.map(t => el("div", { class: "cal-row" }, el("span", {}, flag(t.nationality), teamA(t.id, t.name), el("span", { class: "name" }, t.series)),
        el("span", { class: "muted", style: "flex:0" }, t.years + (t.shutDown ? " · shut down" : "")))))) : null);
}

// 1.4: every track, and a track's page: its races and winners, all layouts together or one at a time
const km = metres => (metres / 1000).toFixed(3) + " km";
async function renderTracks() {
  const tracks = await api("/track-list");
  const find = el("input", { type: "search", placeholder: "Find a track", "aria-label": "Find a track" });
  const body = el("div", {});
  const draw = () => {
    const q = find.value.trim().toLowerCase();
    const rows = tracks.filter(t => t.name.toLowerCase().includes(q));
    fill(body, rows.length ? table([{ label: "Track" }, { label: "Layouts", fixed: true }, { label: "Races", num: true }, { label: "Last raced", num: true }], rows.map(t => el("tr", {},
      el("td", {}, flag(t.country), trackA(t.id, t.name)),
      el("td", {}, t.layouts.map(l => el("span", { style: "margin-right:12px" }, t.layouts.length > 1 ? l.name + " " : null, trackTag(l.type), disciplineTag(l.discipline), el("span", { class: "muted" }, " " + km(l.lengthMetres))))),
      el("td", { class: "num" }, t.races), el("td", { class: "num" }, t.last ?? "–"))), { sort: true, key: "tracks" }) : el("p", { class: "muted" }, "No tracks found."));
  };
  find.addEventListener("input", draw);
  draw();
  show(el("h1", {}, "Tracks"), el("section", { class: "panel" }, el("div", { class: "form" }, find), body));
}

async function renderTrack(id) {
  const data = await api("/track?id=" + id);
  const several = data.layouts.length > 1;
  let picked = data.picked ?? null;
  const body = el("div", {});
  const winsTable = (label, rows, cell) => el("section", { class: "panel" }, el("h2", {}, label),
    rows.length ? table([{ label: "" }, { label: label === "Most wins: drivers" ? "Driver" : "Team" }, { label: "Wins", num: true }], rows.map(r => {
      const place = rows.findIndex(x => x.wins === r.wins) + 1;
      return el("tr", { class: posClass(place) }, el("td", { class: "pos" }, place), el("td", {}, cell(r)), el("td", { class: "num pts" }, r.wins));
    })) : el("p", { class: "muted" }, "Nobody yet."));
  const draw = () => {
    const layout = data.layouts.find(l => l.id === picked);
    const part = layout || data;
    const nameOf = Object.fromEntries(data.layouts.map(l => [l.id, l.name]));
    const rows = data.results.filter(r => !layout || r.layoutId === layout.id);
    const tab = (label, value) => {
      const b = el("button", { type: "button", "aria-selected": String(picked === value) }, label);
      b.addEventListener("click", () => { picked = value; draw(); });
      return b;
    };
    fill(body,
      several ? el("div", { class: "tabs" }, tab("All layouts", null), data.layouts.map(l => tab(l.name, l.id))) : null,
      el("section", { class: "panel" },
        el("ul", { class: "list" }, (layout ? [layout] : data.layouts).map(l => el("li", {},
          el("span", {}, several ? l.name + " " : null, trackTag(l.type), disciplineTag(l.discipline), " " + km(l.lengthMetres),
            l.earlier.length ? el("span", { class: "muted" }, " · before: " + [...l.earlier].reverse().map(e => e.type.toLowerCase() + ", " + km(e.lengthMetres) + " (to " + e.to + ")").join("; ")) : null),
          el("span", { class: "muted" }, l.races + (l.races === 1 ? " race" : " races") + (l.first ? " · " + (l.first === l.last ? l.first : l.first + "–" + l.last) : "")))))),
      el("div", { class: "grid" }, winsTable("Most wins: drivers", part.drivers, driverChip), winsTable("Most wins: teams", part.teams, teamChip)),
      el("section", { class: "panel" }, el("h2", {}, "Races", el("span", { class: "badge" }, part.races)),
        rows.length ? table([{ label: "Season" }, { label: "Race" }, ...(several && !layout ? [{ label: "Layout" }] : []), { label: "Winner" }, { label: "Team" }, { label: "Pole" }, { label: "Laps", num: true }],
          rows.map(r => el("tr", {}, el("td", {}, r.year, el("span", { class: "muted" }, " · week " + r.week)),
            el("td", {}, r.raceName || r.series, r.raceName ? el("span", { class: "name" }, r.series) : null),
            several && !layout ? el("td", { class: "muted" }, nameOf[r.layoutId]) : null,
            el("td", {}, r.winners ? r.winners.flatMap((d, i) => [i ? " / " : null, driverChip(d)]) : "–"),
            el("td", { class: "muted" }, r.team ? teamA(r.team.id, r.team.name) : "–"), el("td", {}, r.pole ? driverChip(r.pole) : "–"), el("td", { class: "num" }, r.laps))), { sort: true, limit: 50 })
          : el("p", { class: "muted" }, "No races here yet.")));
  };
  draw();
  show(el("h1", {}, flag(data.country), data.name),
    data.earlierNames.length ? el("p", { class: "sub" }, "Formerly " + [...data.earlierNames].reverse().map(n => n.name + " (to " + n.to + ")").join(", ")) : null, body);
}

// "Formerly X (2027–2029)", or nothing for a name never changed
function formerly(names) {
  if (!names || !names.length) return null;
  return el("p", { class: "sub" }, "Formerly " + [...names].reverse().map(n => n.name + " (" + (n.from === n.to ? n.from : n.from + "–" + n.to) + ")").join(", "));
}

async function renderTeam(id) {
  const t = await api("/team?id=" + id);
  show(
    el("p", { class: "crumb" }, link("#/teams", "Teams"), " › " + t.pyramid + " › " + t.series),
    el("h1", {}, flag(t.nationality), t.name),
    formerly(t.formerNames),
    el("p", { class: "facts" }, el("span", {}, "Owned by ", orgA(t.organization.id, t.organization.name)), fact("Nationality", t.nationalityName),
      fact("Tier", t.tier), fact("Since", t.firstSeason), fact(t.shutDown ? "Shut down" : "Folded", t.folded)),
    el("div", { class: "grid" },
      el("section", { class: "panel" }, el("h2", {}, "Drivers"), t.drivers.length ? el("div", { class: "chips" }, t.drivers.map(driverChip)) : el("p", { class: "muted" }, "None signed.")),
      t.reserves.length ? el("section", { class: "panel" }, el("h2", {}, "Reserves"), el("div", { class: "chips" }, t.reserves.map(driverChip))) : null),
    el("section", { class: "panel" }, el("h2", {}, "Seasons"),
      t.seasons.length ? table([{ label: "Year" }, { label: "Drivers" }, { label: "Wins", num: true }, { label: "Pts", num: true }, { label: "Pos", num: true }],
        [...t.seasons].reverse().map(r => el("tr", { class: posClass(r.position) }, el("td", {}, r.final ? link("#/table/" + t.seriesId + "/" + r.year, r.year) : r.year,
            r.name !== t.name ? el("span", { class: "name" }, r.name) : null),
          el("td", {}, el("div", { class: "chips" }, r.drivers.map(driverChip))), el("td", { class: "num" }, r.wins), el("td", { class: "num pts" }, r.points),
          el("td", { class: "num" }, r.final ? (r.position ?? "–") : "live"))))
        : el("p", { class: "muted" }, "No races yet.")),
    t.allDrivers.length ? el("section", { class: "panel" }, el("h2", {}, "Everyone who has raced for " + t.name), el("div", { class: "chips" }, t.allDrivers.map(driverChip))) : null);
}

async function renderOrgs() {
  const orgs = await api("/organizations");
  show(el("p", { class: "crumb" }, link("#/teams", "Teams")), el("h1", {}, "Organizations"),
    el("section", { class: "panel" }, table([{ label: "Organization" }, { label: "Style" }, { label: "Teams", num: true }, { label: "Balance", num: true }],
      orgs.filter(o => o.active).sort((a, b) => b.balance - a.balance).map(o => el("tr", {}, el("td", {}, orgA(o.id, o.name)), el("td", { class: "muted" }, o.style),
        el("td", { class: "num" }, o.teams), el("td", { class: "num" }, money(o.balance)))), { sort: true, key: "orgs" })));
}

async function renderOrg(id) {
  const o = await api("/organization?id=" + id);
  const lines = ["Tier income", "Prize money", "Sponsorship", "Subsidies received", "Salaries", "Running costs", "Net"];
  show(
    el("p", { class: "crumb" }, link("#/orgs", "Organizations")),
    el("h1", {}, o.name),
    formerly(o.formerNames),
    el("p", { class: "facts" }, fact("Management", o.style), fact("Founded", o.founded), o.active ? null : fact("Inactive since", o.inactiveSince)),
    el("div", { class: "stats" }, stat("Balance", money(o.balance)), o.debtThreshold != null ? stat("Cuts below", money(-o.debtThreshold)) : null,
      stat("Teams", o.teams.filter(t => t.active).length), stat("Academy", o.academy.length)),
    el("div", { class: "grid" },
      el("section", { class: "panel" }, el("h2", {}, "Teams"), el("div", { class: "cal" }, o.teams.map(t => el("div", { class: "cal-row" },
        el("span", {}, flag(t.nationality), teamA(t.id, t.name), el("span", { class: "name" }, t.series)), el("span", { class: "muted", style: "flex:0" }, t.active ? "" : "folded"))))),
      el("section", { class: "panel" }, el("h2", {}, "Academy"), o.academy.length ? el("div", { class: "chips" }, o.academy.map(driverChip)) : el("p", { class: "muted" }, "Nobody at the moment."))),
    o.finances.length ? el("section", { class: "panel" }, el("h2", {}, "Balance"),
      lineChart({ labels: ["Start", ...o.finances.map(f => String(f.year))], series: [{ name: "Balance", values: [o.startingBalance, ...o.finances.map(f => f.closingBalance)] }],
        format: moneyText, zero: true, reference: o.debtThreshold != null ? { value: -o.debtThreshold, label: "Cuts below " + moneyText(-o.debtThreshold) } : null }),
      o.cappedAfter ? el("p", { class: "muted" }, "The drop after " + o.cappedAfter + " isn't a loss: when running costs arrived in version 1.3, balances were capped once at three times the debt threshold.") : null) : null,
    el("section", { class: "panel" }, el("h2", {}, "Finances"),
      o.finances.length ? [...o.finances].reverse().map(f => el("div", { style: "margin-bottom:16px" },
        el("p", { class: "crumb" }, f.year + " · net ", money(f.net, true), " · closing balance ", money(f.closingBalance), f.subsidiesPaid ? " · academy subsidies paid " : "", f.subsidiesPaid ? money(-f.subsidiesPaid) : ""),
        table([{ label: "Team" }, ...lines.map(l => ({ label: l, num: true }))],
          f.teams.map(t => el("tr", {}, el("td", {}, teamChip(t.team)), el("td", { class: "num" }, money(t.tierIncome)), el("td", { class: "num" }, money(t.prizeMoney)),
            el("td", { class: "num" }, money(t.sponsorship)), el("td", { class: "num" }, money(t.subsidiesReceived)), el("td", { class: "num" }, money(-t.salaries)), el("td", { class: "num" }, money(-t.runningCosts)),
            el("td", { class: "num pts" }, money(t.net, true)))))))
        : el("p", { class: "muted" }, "No seasons settled yet. Finances are settled at the start of each offseason.")));
}

// 1.4: runs of three titles or a team's ten race wins, current ones first
function dynastyPanel(runs) {
  const box = el("div", {});
  let all = false;
  const draw = () => {
    const more = !all && runs.length > 10 ? el("button", { type: "button", class: "ghost" }, "Show all " + runs.length) : null;
    if (more) more.addEventListener("click", () => { all = true; draw(); });
    fill(box, runs.length ? table([{ label: "Who" }, { label: "Run" }, { label: "Series" }, { label: "Years" }], (all ? runs : runs.slice(0, 10)).map(r => el("tr", {},
      el("td", {}, r.driver ? driverChip(r.driver) : teamChip(r.team)), el("td", {}, r.what),
      el("td", { class: "muted" }, r.series), el("td", {}, r.from === r.to ? r.from : r.from + "–" + r.to, r.current ? el("span", { class: "tag purple" }, "Still going") : null))))
      : el("p", { class: "muted" }, "None yet."), more);
  };
  draw();
  return el("section", { class: "panel" }, el("h2", {}, "Dynasties"),
    el("p", { class: "muted" }, "Three titles in a row in a series, or ten race wins in a row by a team."), box);
}

// 1.4: every year's new drivers, scored by their best careers
async function renderClasses() {
  const data = await api("/rookie-classes");
  const rows = [...data.classes].sort((a, b) => (b.score ?? -1) - (a.score ?? -1) || b.year - a.year);
  const body = table([{ label: "Rank", number: true, up: true }, { label: "Class", number: true }, { label: "Best drivers", fixed: true }, { label: "Drivers", num: true }, { label: "Active", num: true }, { label: "At this age", num: true, up: true }, { label: "Score", num: true }],
    rows.map(c => el("tr", { class: posClass(c.rank) },
      el("td", { class: "pos" }, c.rank ?? "–"),
      el("td", {}, link("#/class/" + c.year, c.startingField ? c.year + " starting field" : c.year)),
      el("td", {}, c.best.length ? c.best.map(driverChip) : el("span", { class: "muted" }, "Nobody has scored yet")),
      el("td", { class: "num" }, c.drivers), el("td", { class: "num" }, c.active),
      el("td", { class: "num" }, c.sameAge ? ordinal(c.sameAge.rank) + " of " + c.sameAge.of : "–"),
      el("td", { class: "num pts" }, c.score ?? "–"))), { sort: true, key: "classes" });
  show(el("p", { class: "crumb" }, link("#/history", "History")), el("h1", {}, "Rookie classes"),
    el("p", { class: "sub" }, "A class's score is the Hall of Fame points of its best " + data.counted + " drivers so far. Points come late in a career, so \"At this age\" compares a class with the older ones after the same number of seasons. The starting field isn't ranked."),
    el("section", { class: "panel" }, body));
}

async function renderClass(year) {
  const c = await api("/rookie-class?year=" + year);
  const body = table([{ label: "" }, { label: "Driver" }, { label: "Career", fixed: true }, { label: "Starts", num: true }, { label: "Wins", num: true }, { label: "Podiums", num: true }, { label: "Titles", num: true }, { label: "HoF pts", num: true }],
    c.roster.map((d, i) => el("tr", {}, el("td", { class: "pos" }, i + 1),
      el("td", {}, driverChip(d), d.inducted ? el("span", { class: "tag purple" }, "Hall of Fame") : null),
      el("td", { class: "muted" }, (d.retired ? c.year + "–" + d.retired : "Active") + " · " + (d.topTier ? "top tier" : d.starts ? "lower tiers" : "never raced") + " · started at " + d.debutAge),
      el("td", { class: "num" }, d.starts), el("td", { class: "num" }, d.wins), el("td", { class: "num" }, d.podiums), el("td", { class: "num" }, d.titles || ""),
      el("td", { class: "num pts" }, d.points))), { sort: true, limit: 50 });
  show(
    el("p", { class: "crumb" }, link("#/classes", "Rookie classes"), c.previous ? link("#/class/" + c.previous, " ← " + c.previous) : null, c.next ? link("#/class/" + c.next, " " + c.next + " →") : null),
    el("h1", {}, c.startingField ? c.year + " starting field" : "Class of " + c.year),
    c.startingField ? el("p", { class: "sub" }, "The drivers the career began with. They aren't a rookie class, so they have no score.") : null,
    el("div", { class: "stats" }, c.startingField ? null : stat("Score", c.score), c.rank ? stat("All-time rank", ordinal(c.rank) + " of " + c.ranked) : null,
      c.sameAge ? stat("After " + c.sameAge.seasons + (c.sameAge.seasons === 1 ? " season" : " seasons"), ordinal(c.sameAge.rank) + " of " + c.sameAge.of) : null,
      stat("Drivers", c.drivers), stat("Raced", c.raced), stat("Top tier", c.topTier), stat("Winners", c.winners), stat("Champions", c.champions), stat("Hall of Fame", c.inducted), stat("Active", c.active)),
    el("section", { class: "panel" }, el("h2", {}, "Drivers"), c.startingField ? null : el("p", { class: "muted" }, "The first " + c.counted + " make up the score."), body));
}

async function renderHistory() {
  const seasons = await api("/history");
  show(el("h1", {}, "History"), el("p", { class: "sub" }, link("#/classes", "Rookie classes"), " compares each year's new drivers."));
  if (!seasons.length) return show(el("p", { class: "sub" }, "No season has finished yet."));
  show(dynastyPanel(await api("/dynasties")));
  const order = orderedSeries(state.pyramids, state.series).map(s => s.id);
  for (const season of seasons) {
    const champions = [...season.champions].sort((a, b) => order.indexOf(a.seriesId) - order.indexOf(b.seriesId));
    show(el("section", { class: "panel season-card" }, el("h2", {}, season.year),
      el("div", { class: "champions" }, champions.map(c => el("div", { class: "champion" },
        el("div", { class: "series" }, link("#/table/" + c.seriesId + "/" + season.year, (state.pyramids.length > 1 ? pyramidName(c.pyramidId) + " › " : "") + c.series)),
        el("div", { class: "who" }, flag(c.driver.nationality), driverA(c.driver.id, c.driver.name),
          ...(c.coChampions || []).flatMap(d => [el("span", { class: "muted" }, " / "), flag(d.nationality), driverA(d.id, d.name)])),
        el("div", { class: "team" }, c.driverPoints + " pts · Teams: ", flag(c.team.nationality), teamA(c.team.id, c.team.name), " (" + c.teamPoints + ")"))))));
  }
}

// A driver, or a shared car's crew (codes joined, names on hover)
function crewCell(e) {
  if (!e.crew) return el("span", {}, flag(e.nationality), driverA(e.driverId, el("span", { class: "code" }, e.code), el("span", { class: "name" }, e.name)));
  return el("span", {}, e.crew.flatMap((d, i) => [i ? " / " : "", flag(d.nationality), driverA(d.id, el("span", { class: "code", title: d.name }, d.code))]));
}

// Every class in one order (class by class), with gaps to the overall leader
function overallTable(rows) {
  const leader = rows[0];
  return el("div", {}, el("h2", { style: "margin-top:20px" }, "Overall"),
    table([{ label: "Pos" }, { label: "Class" }, { label: "Driver" }, { label: "Team" }, { label: "Time / status" }],
      rows.map(r => {
        let time = r.status;
        if (r === leader && r.timeMillis) time = raceTime(r.timeMillis);
        else if (r.status === "Finished" && leader && r.laps === leader.laps) time = "+" + raceTime(r.timeMillis - leader.timeMillis);
        else if (r.status === "Finished" && leader) time = "+" + (leader.laps - r.laps) + (leader.laps - r.laps === 1 ? " lap" : " laps");
        return el("tr", {}, el("td", { class: "pos" }, r.position ?? "–"),
          el("td", {}, el("span", { class: "tag" }, r.className), r.classPosition ? el("span", { class: "muted" }, " P" + r.classPosition) : null),
          el("td", {}, crewCell(r)),
          el("td", { class: "muted" }, teamA(r.teamId, r.team)), el("td", {}, time));
      })));
}

// Where a series' playoffs stand, in a line
function playoffNote(p) {
  if (!p.started) return "Playoffs: the top " + p.qualifiers + " after the regular season go through (race winners first). " + p.regularRacesLeft + " regular-season " + (p.regularRacesLeft === 1 ? "race" : "races") + " left.";
  if (p.complete) return "Decided in the playoffs: the champion first, then each round's eliminated drivers. Points are for the whole season.";
  if (p.round === p.rounds) return "Playoffs: the final. Points are for the whole season; the playoff column shows the final round.";
  return "Playoffs: round " + p.round + " of " + p.rounds + ", the top " + p.advancing + " go through (a race winner in the round is through). Points are for the whole season; the playoff column shows round points.";
}
// A driver's playoff mark: through, in (with round points), eliminated, finalist or champion
function playoffCell(d) {
  if (!d.playoff) return "";
  const pts = d.playoffPoints !== undefined ? el("span", { class: "muted" }, " " + d.playoffPoints) : null;
  if (d.playoff === "CHAMPION") return el("span", {}, el("span", { class: "tag purple" }, "Champion"));
  if (d.playoff === "FINALIST") return el("span", {}, el("span", { class: "tag" }, "Final"), pts);
  if (d.playoff === "THROUGH") return el("span", {}, el("span", { class: "tag purple" }, "Through"), pts);
  if (d.playoff === "ELIMINATED") return el("span", { class: "muted" }, "Out in round " + d.outInRound);
  return el("span", {}, el("span", { class: "tag" }, "In"), pts);
}

async function renderTable(seriesId, year) {
  const data = await api("/final-table?series=" + seriesId + "&year=" + year);
  const p = data.playoffs;
  const series = state.series.find(s => s.id === seriesId);
  show(
    el("p", { class: "crumb" }, link("#/history", "History"), series ? " › " + pyramidName(series.pyramidId) : ""),
    el("h1", {}, data.year + " " + data.series),
    await pointsChart(seriesId, year).then(c => c ? el("section", { class: "panel" }, c) : null).catch(() => null),
    el("div", { class: "grid" },
      el("section", { class: "panel" }, el("h2", {}, "Drivers"), p ? el("p", { class: "muted" }, playoffNote(p)) : null,
        table([{ label: "Pos", number: true, up: true }, { label: "No.", number: true, up: true }, { label: "Driver" }, ...(p ? [{ label: "Playoffs", fixed: true }] : []), { label: "Pts", num: true }],
        data.drivers.map(d => el("tr", { class: posClass(d.position) }, el("td", { class: "pos" }, d.position), el("td", {}, plate(d.number)),
          el("td", {}, flag(d.nationality), driverA(d.id, el("span", { class: "code" }, d.code), el("span", { class: "name" }, d.name))),
          p ? el("td", {}, playoffCell(d)) : null, el("td", { class: "num pts" }, d.points))), { sort: true })),
      el("section", { class: "panel" }, el("h2", {}, "Teams"), table([{ label: "Pos", number: true, up: true }, { label: "Team" }, { label: "Pts", num: true }],
        data.teams.map(t => el("tr", { class: posClass(t.position) }, el("td", { class: "pos" }, t.position), el("td", {}, flag(t.nationality), teamA(t.id, t.name)),
          el("td", { class: "num pts" }, t.points))), { sort: true }))));
}

const newsItem = item => el("li", { class: "news" },
  el("span", {}, item.headline),
  item.drivers.length || item.teams.length ? el("span", { class: "chips" }, item.drivers.map(driverChip), item.teams.map(teamChip)) : null);

// The newest few stories, filled in when they arrive
function latestPanel() {
  const panel = el("section", { class: "panel" }, el("h2", {}, "Latest"), el("p", { class: "muted" }, "Loading…"));
  api("/news").then(data => {
    const items = data.items.slice(-6).reverse();
    if (!items.length) { panel.remove(); return; }
    fill(panel, el("h2", {}, "Latest", " ", link("#/news", el("span", { class: "badge" }, "All news"))), el("ul", { class: "list" }, items.map(newsItem)));
  }).catch(() => panel.remove());
  return panel;
}

// 1.4: one series before a season: champions, tips, moves, what's new and who to watch
async function renderPreview(year, seriesId) {
  const data = await api("/season-preview?" + [year ? "year=" + year : null, seriesId !== null ? "series=" + seriesId : null].filter(Boolean).join("&"));
  if (!data.years.length) return show(el("h1", {}, "Season preview"), el("p", { class: "sub" }, "The first preview comes with the second season."));
  const go = () => { location.hash = "#/preview/" + years.value + "/" + series.value; };
  const years = el("select", { "aria-label": "Season" }, [...data.years].reverse().map(y => el("option", { value: y, selected: y === data.year }, y)));
  const several = new Set(data.series.map(s => s.pyramid)).size > 1;
  const series = el("select", { "aria-label": "Series" }, data.series.map(s => el("option", { value: s.id, selected: s.id === data.picked }, (several ? s.pyramid + " › " : "") + s.name)));
  years.addEventListener("change", go);
  series.addEventListener("change", go);
  const moves = (title, rows, empty) => rows.length || empty ? el("section", { class: "panel" }, el("h2", {}, title, el("span", { class: "badge" }, rows.length)),
    rows.length ? el("ul", { class: "list" }, rows.map(m => el("li", {}, el("span", {}, driverChip(m.driver), " ", teamChip(m.team)), el("span", { class: "muted" }, m.note)))) : el("p", { class: "muted" }, empty)) : null;
  const trackList = list => list.flatMap((t, i) => [i ? ", " : null, flag(t.country), trackA(t.id, t.name)]);
  const champions = data.champions;
  const changes = [
    data.newTeams.length ? el("li", {}, el("span", {}, "New teams"), el("span", { class: "chips" }, data.newTeams.map(teamChip))) : null,
    data.goneTeams.length ? el("li", {}, el("span", {}, "Gone"), el("span", { class: "chips" }, data.goneTeams.map(teamChip))) : null,
    data.newTracks.length ? el("li", {}, el("span", {}, "New on the calendar"), el("span", {}, trackList(data.newTracks))) : null,
    data.goneTracks.length ? el("li", {}, el("span", {}, "Off the calendar"), el("span", {}, trackList(data.goneTracks))) : null].filter(Boolean);
  show(el("p", { class: "crumb" }, link("#/news", "News")), el("h1", {}, data.year + " season preview"),
    el("div", { class: "actions", style: "margin-bottom:16px" }, years, series),
    el("div", { class: "grid" },
      el("section", { class: "panel flag" }, el("h2", {}, "Defending champions"),
        champions ? el("ul", { class: "list" }, champions.drivers.map(d => el("li", {}, driverChip(d), el("span", { class: "muted" }, d.note))),
          el("li", {}, teamChip(champions.team), el("span", { class: "muted" }, "teams' champions")), champions.dynasties.map(d => el("li", {}, el("b", {}, d)))) : el("p", { class: "muted" }, "None: this is the series' first season.")),
      el("section", { class: "panel" }, el("h2", {}, "Title contenders"), el("p", { class: "muted" }, "Tipped on last season's results alone, so surprises are likely."),
        data.contenders.length ? el("ul", { class: "list" }, data.contenders.map(c => el("li", {}, el("span", {}, c.drivers.map(driverChip), " ", teamChip(c.team), c.won ? el("span", { class: "tag purple" }, "Won the title") : null), el("span", { class: "muted" }, c.why)))) : el("p", { class: "muted" }, "No results to go on."))),
    el("section", { class: "panel" }, el("h2", {}, "What's new", el("span", { class: "badge" }, data.races + (data.races === 1 ? " race" : " races"))),
      changes.length ? el("ul", { class: "list" }, changes) : el("p", { class: "muted" }, "The same teams and tracks as last season.")),
    moves("Young drivers to watch", data.watch, "No young drivers new to this level."),
    moves("Changed teams", data.switched, "Nobody."), moves("Arrived", data.arrived, "Nobody."), moves("Left", data.left, "Nobody."));
}

async function renderNews() {
  const data = await api("/news" + (view.newsYear ? "?year=" + view.newsYear : ""));
  const picker = el("select", { "aria-label": "Season" }, [...data.years].reverse().map(y => el("option", { value: y, selected: y === data.year }, y)));
  picker.addEventListener("change", () => { view.newsYear = Number(picker.value); render(); });
  const groups = [];
  let current = null;
  for (const item of data.items) {
    const title = item.section === "preseason" ? "Before the season" : item.section === "champions" ? "Champions" : "Week " + (item.week ?? item.round) + (item.raceDay > 1 ? " · race day " + item.raceDay : "");
    if (!current || current.title !== title) { current = { title, items: [] }; groups.push(current); }
    current.items.push(item);
  }
  show(el("h1", {}, data.year + " news"), el("div", { class: "actions", style: "margin-bottom:16px" }, picker, link("#/preview/" + data.year, "Season preview →")),
    groups.length ? groups.reverse().map(g => el("section", { class: "panel" + (g.title === "Champions" ? " flag" : "") }, el("h2", {}, g.title),
      el("ul", { class: "list" }, g.items.map(newsItem))))
      : el("p", { class: "sub" }, "Nothing has happened yet."));
}

async function renderFame() {
  const data = await api("/hall-of-fame");
  const rows = (list, inducted) => table([{ label: "" }, { label: "Driver" }, { label: "Career" }, { label: "Titles", num: true }, { label: "Wins", num: true },
      { label: "Podiums", num: true }, { label: "Poles", num: true }, { label: inducted ? "Inducted" : "", num: true }, { label: "HoF pts", num: true }],
    list.map((r, i) => el("tr", { class: posClass(i + 1) }, el("td", { class: "pos" }, i + 1),
      el("td", {}, flag(r.nationality), driverA(r.id, el("span", { class: "code" }, r.code), el("span", { class: "name" }, r.name))),
      el("td", { class: "muted" }, r.career), el("td", { class: "num" }, r.titles), el("td", { class: "num" }, r.wins), el("td", { class: "num" }, r.podiums),
      el("td", { class: "num" }, r.poles), el("td", { class: "num" }, r.inducted ?? ""), el("td", { class: "num pts" }, r.points))), { sort: true });
  show(el("h1", {}, "Hall of Fame"),
    el("p", { class: "sub" }, "Careers scored by achievement: a title 15, a win 3, a podium 1, a pole 0.5, a fastest lap 0.25, each weighted by the series' standing (the top tier of the top pyramid counts in full). Retired drivers with " + data.threshold + " or more are inducted."),
    el("section", { class: "panel flag" }, el("h2", {}, "Inductees"), data.inductees.length ? rows(data.inductees, true) : el("p", { class: "muted" }, "Nobody has been inducted yet.")),
    el("section", { class: "panel" }, el("h2", {}, "On course"), el("p", { class: "muted" }, "Active drivers already past the line; they'll be inducted when they retire."),
      data.watchList.length ? rows(data.watchList, false) : el("p", { class: "muted" }, "Nobody yet.")));
}

async function renderRecords() {
  const filter = el("select", { "aria-label": "Series" }, el("option", { value: "" }, "All series"),
    orderedSeries(state.pyramids, state.series).map(s => el("option", { value: s.id, selected: view.recordSeries === s.id }, s.crumb)));
  const body = el("div", {}, el("p", { class: "muted" }, "Loading…"));
  const load = async () => {
    const data = await api("/records" + (filter.value ? "?series=" + filter.value : ""));
    const board = (b, drivers) => el("section", { class: "panel" }, el("h2", {}, b.label), b.note ? el("p", { class: "muted" }, b.note) : null,
      b.rows.length ? table([{ label: "" }, { label: drivers ? "Driver" : "Team" }, { label: b.label, num: true }],
        b.rows.map(r => el("tr", { class: posClass(r.place) }, el("td", { class: "pos" }, r.place),
          el("td", {}, flag(r.nationality), drivers ? driverA(r.id, el("span", { class: "code" }, r.code), el("span", { class: "name" }, r.name)) : teamA(r.id, r.name),
            drivers && r.active ? el("span", { class: "tag road" }, "active") : null, r.detail ? el("span", { class: "muted" }, " · ", r.trackId != null ? trackA(r.trackId, r.detail) : r.detail) : null),
          el("td", { class: "num pts" }, r.value))))
        : el("p", { class: "muted" }, "Nobody yet."));
    fill(body, 
      data.singles.length ? el("section", { class: "panel flag" }, el("h2", {}, "Landmarks"),
        el("ul", { class: "list" }, data.singles.map(r => el("li", {}, el("span", {}, el("b", {}, r.label + (r.driver || r.team ? ": " : "")),
            r.driver ? [flag(r.driver.nationality), driverA(r.driver.id, r.driver.name)] : r.team ? [flag(r.team.nationality), teamA(r.team.id, r.team.name)] : null),
          el("span", { class: "muted" }, r.detail))))) : el("p", { class: "muted" }, "No races yet."),
      data.guestWins && data.guestWins.length ? el("section", { class: "panel" }, el("h2", {}, "Guest winners"),
        el("ul", { class: "list" }, data.guestWins.map(r => el("li", {}, el("span", {}, flag(r.nationality), driverA(r.id, r.name)), el("span", { class: "muted" }, r.detail))))) : null,
      data.rivalries && data.rivalries.length ? el("section", { class: "panel" }, el("h2", {}, "Greatest rivalries"),
        el("p", { class: "muted" }, "Close fights at the front and championship one-twos, top tiers counting most."),
        el("ul", { class: "list" }, data.rivalries.map(r => el("li", {}, el("span", {}, driverChip(r.driver), " vs ", driverChip(r.rival), r.teammates ? el("span", { class: "tag road" }, "teammates") : null),
          el("span", { class: "muted" }, r.closeFights + " close fights" + (r.titleFights.length ? " · title fights: " + r.titleFights.join(", ") : "")))))) : null,
      el("h2", { style: "margin-top:8px" }, "Drivers"), el("div", { class: "grid" }, data.drivers.map(b => board(b, true))),
      el("h2", {}, "Teams"), el("div", { class: "grid" }, data.teams.map(b => board(b, false))));
  };
  filter.addEventListener("change", () => { view.recordSeries = filter.value ? Number(filter.value) : null; load().catch(e => toast(e.message)); });
  show(el("h1", {}, "Record book"), el("div", { class: "actions", style: "margin-bottom:16px" }, filter), body);
  await load();
}

// ------------------------------------------------------------------ quit

// Save as: a copy under a new name, which becomes the career being played
const saveAsButton = document.getElementById("save-as");
saveAsButton.addEventListener("click", () => {
  const name = prompt("Save a copy of this career as:", state.saveName + " copy");
  if (name === null || !name.trim()) return;
  act(saveAsButton, async () => { await refresh(await api("/save-as", { name: name.trim() })); toast("Saved as " + name.trim() + "; you're now playing that copy"); });
});

// Main menu: the career is saved and closed, then the save list shows
const menuButton = document.getElementById("menu");
menuButton.addEventListener("click", () => act(menuButton, async () => {
  const next = await api("/close", {});
  history.replaceState(null, "", location.pathname);
  view.pyramid = view.series = view.round = view.newsYear = view.recordSeries = null;
  refresh(next);
}));

const quitButton = document.getElementById("quit");
quitButton.addEventListener("click", async () => {
  if (!confirm("Quit the game? Your career is saved automatically.")) return;
  await act(quitButton, async () => {
    await api("/quit", {});
    fill(app, el("h1", {}, "The game has closed"), el("p", { class: "sub" }, "You can close this tab. Run the game again to keep playing."));
    document.getElementById("career").textContent = "";
    quitButton.hidden = true;
  });
});

// Theme: Auto follows the system; Dark and Light override it (remembered in this browser)
const themeButton = document.getElementById("theme");
const themes = ["auto", "dark", "light"];
function applyTheme(theme) {
  if (theme === "auto") document.documentElement.removeAttribute("data-theme");
  else document.documentElement.setAttribute("data-theme", theme);
  themeButton.textContent = { auto: "Theme: auto", dark: "Theme: dark", light: "Theme: light" }[theme];
  themeButton.dataset.theme = theme;
}
let savedTheme = "auto";
try { savedTheme = localStorage.getItem("theme") || "auto"; } catch (e) { /* storage unavailable */ }
applyTheme(themes.includes(savedTheme) ? savedTheme : "auto");
themeButton.addEventListener("click", () => {
  const next = themes[(themes.indexOf(themeButton.dataset.theme) + 1) % themes.length];
  applyTheme(next);
  try { localStorage.setItem("theme", next); } catch (e) { /* storage unavailable */ }
});

window.addEventListener("hashchange", () => { if (state) render(); });

refresh().catch(e => {
  fill(app, el("h1", {}, "Can't reach the game"), el("p", { class: "sub" }, token ? e.message : "Open the game from the address printed in your terminal."));
});
