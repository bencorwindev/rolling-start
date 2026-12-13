# Rolling Start

A racing universe simulator. You're the commissioner: design pyramids of racing
series, then watch drivers, teams and organizations rise and fall, season after
season. Careers progress and fade, teams chase money and talent, academies feed
young drivers upward, and the record book fills itself in.

It runs on your own computer and you play it in your web browser. Nothing is sent
anywhere.

![The title fight: points after each race and the live standings](docs/screenshots/standings.png)

## What's in it

- **Your universe, your rules.** Build pyramids of series with their own scoring,
  race lengths, tracks (road, street and oval) and teams, or jump in with Quick Start.
- **Change it as you go.** Between seasons, rename series, teams and organizations
  (history keeps the old names), switch points systems, and change grid sizes, cars
  per team and race lengths. Add series, classes and tracks at any offseason.
- **Every kind of racing.** Races can run to a lap count, a distance or a time
  (a 24-hour race included), and any single race can have its own length. Longer
  races see more retirements.
- **Stages and playoffs.** Split races into stages with points at each one, and
  decide titles with elimination playoffs: field size, rounds, the final and
  playoff points are all yours to set.
- **Endurance.** Run several classes in one race, each with its own title, and
  share cars between two or three drivers who split the result. Single-seater
  drivers can take an endurance seat on the weekends their own series is off.
- **A real calendar.** Each series races on its own weekends through a 52-week
  year, and races like a 500-miler can be opened to guest entries from teams in
  other series, with the slowest qualifiers bumped from the grid.
- **Hidden ratings, real drama.** Every driver and car has ratings you never see.
  Races are decided by dice and skill, so some seasons are runaway titles and others
  go to the final round.
- **Living careers.** Drivers improve, peak and decline; rookies arrive every year;
  veterans retire. Prodigies, injuries, illness and call-ups all happen along the way.
- **A full offseason.** Finances are settled, teams are cut when money runs out,
  new teams join, academies recruit, contracts are re-signed, and a market fills
  every seat. Mid-season, struggling drivers can be dropped and replaced.
- **Money that matters.** Organizations have management styles, budgets, prize
  money, sponsors and debt; you can see every line of their finances.
- **History.** Standings, race results, driver and team pages, news, a record book,
  rivalries, teammate head-to-heads, a Hall of Fame and charts. Season previews tip the
  title contenders, tracks have their own pages and layouts, rookie classes are ranked
  against each other, and dynasties are followed while they last.

## A look around

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/season.png" alt="The season screen with the latest news"><br><sub><b>The season</b>: run the next round or the rest of the season, with the news as it happens.</sub></td>
    <td width="50%"><img src="docs/screenshots/race.png" alt="A race result with its summary"><br><sub><b>Race results</b>: winner, pole, fastest lap, the biggest climber and every finisher.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/driver.png" alt="A driver's career page"><br><sub><b>Drivers</b>: careers, contracts, teammate head-to-heads and rivals.</sub></td>
    <td width="50%"><img src="docs/screenshots/organization.png" alt="An organization's balance and finances"><br><sub><b>Organizations</b>: money in and out, and how close they are to cutting a team.</sub></td>
  </tr>
  <tr>
    <td colspan="2"><img src="docs/screenshots/history.png" alt="Champions by season"><br><sub><b>History</b>: every season's champions, with the record book and Hall of Fame alongside.</sub></td>
  </tr>
</table>

## Playing

### 1. Install Java

Rolling Start needs **Java 21 or newer**. If you don't have it, download a free
build from [Adoptium](https://adoptium.net) (choose the latest LTS version for your
system). To check, open a terminal and run `java -version`.

### 2. Download the game

Download `rolling-start-<version>.jar` from this repository's **Releases** page.

### 3. Run it

Open a terminal in the folder where you saved the jar and run:

```
java -jar rolling-start-1.4.0.jar
```

(Use the version number of the file you downloaded.)

Your browser opens on the game. If it doesn't, copy the address printed in the
terminal into your browser.

- **Keep the terminal open while you play.** Closing it stops the game.
- **Quit** from the button in the game's top bar, or close the terminal.
- **Saving is automatic**: after every round and at every offseason pause.
- **Saves live in** `~/.rolling-start/saves` (your home folder). Replacing the jar
  with a newer version keeps them; older saves are converted when they load.

## Building from source

You need a JDK (21 or newer) and [Maven](https://maven.apache.org).

```
mvn package
java -jar target/rolling-start-*.jar
```

`mvn package` runs the full test suite first; `mvn package -DskipTests` skips it.
`mvn test` runs the tests alone.

The code is in `src/main/java/io/rollingstart`:

- the model and `World`, which owns everything and enforces the rules and their timing;
- `engine`, which runs races, seasons, the offseason, the market and the generators,
  acting only through `World`;
- `server`, the local web server and the page's data;
- `src/main/resources/web`, the page itself (plain HTML, CSS and JavaScript).

Every tunable number (odds, weights, money) lives in the `Rules` classes, each
with a comment explaining what it does.

## Good to know

**Nothing real ships with the game.** No real series, teams, tracks or drivers are
included; every name is generated from per-country name pools. If you type real
names into your own universe, that's your content.

**About the save check.** Each save has a `.sha256` file next to it holding a hash
of the save. It catches damaged or casually edited saves, which then won't load.
It isn't anti-cheat: anyone determined can recompute it.

**Your computer only.** The game's server listens on 127.0.0.1 (your own machine)
on a random port, and every request needs a one-time token from the address it
opens, so other websites and other computers can't reach it.

## Licence and credits

Rolling Start is released under the [MIT License](LICENSE).

It includes [Gson](https://github.com/google/gson) (Apache 2.0), the
[Barlow Condensed](https://github.com/jpt/barlow) typeface (SIL Open Font License)
and name data from [Wikidata](https://www.wikidata.org) (CC0). See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
