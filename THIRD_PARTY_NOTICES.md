# Third-party notices

Rolling Start includes the following third-party material. The full licence texts
are in [`src/main/resources/licenses`](src/main/resources/licenses), and are also
inside the released jar under `licenses/`.

| Component | Used for | Licence |
|---|---|---|
| [Gson](https://github.com/google/gson) 2.10.1, by Google | Reading and writing saves | Apache License 2.0 (`licenses/gson-Apache-2.0.txt`) |
| [Barlow Condensed](https://github.com/jpt/barlow), by The Barlow Project Authors | The interface's display typeface | SIL Open Font License 1.1 (`licenses/barlow-condensed-OFL.txt`) |
| Name data from [Wikidata](https://www.wikidata.org) | The per-country first-name and surname pools in `src/main/resources/names` | CC0 1.0 (public domain dedication) |

The name pools were built by `tools/names` from Wikidata through the
[QLever](https://qlever.dev) endpoint. Wikidata's structured data is released under
CC0, so no attribution is required, but it's given here with thanks.
