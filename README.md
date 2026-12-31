# surfira
SURFIRA is where the rhythm of the ocean meets mindful movement. Born from a love for the waves, our surf community is dedicated to guiding beginners and seasoned riders alike into deeper harmony with the sea.

## Where things are

```text
surfira/                      <- repository root: open the command line here for the website (UI)
├── src/                      website pages, layouts, components and styles
├── public/                   website images and static files
├── package.json              website dependencies and npm scripts
└── backend/                  <- open the command line here for the backend
    ├── mvnw, mvnw.cmd        Maven wrapper (macOS/Linux, Windows)
    └── notification-worker/  the booking notification Lambda
```

To open a command line in a folder on Windows, open the folder in File Explorer, click the address
bar, type `cmd` and press Enter. Or open Command Prompt and change to the folder with `cd`:

| For | Folder | Command Prompt |
| --- | --- | --- |
| Website (UI) | `surfira\` | `cd C:\path\to\surfira` |
| Backend | `surfira\backend\` | `cd C:\path\to\surfira\backend` |

Replace `C:\path\to\surfira` with the folder you cloned or unzipped the repository into. The
command line shows the folder it is in before the `>`, for example
`C:\path\to\surfira\backend>`.

## Website

The site is built with [Astro](https://astro.build) and deployed to GitHub Pages. Run these from
the **repository root** (`surfira/`):

```sh
npm install      # once
npm run dev      # local preview at http://localhost:4321/surfira/
npm run build    # production build into dist/
```

Command Prompt runs these as they are. If PowerShell refuses `npm` with "running scripts is
disabled on this system", use Command Prompt instead, or `npm.cmd` in place of `npm`.

Pages live in `src/pages/`, shared header and footer in `src/layouts/Layout.astro`, and colors and styles in `src/styles/global.css`. Text marked "Placeholder" still needs real content.

### Using React

React components go in `src/components/` as `.jsx` files and can be used in any `.astro` page. Add `client:load` when a component needs to be interactive in the browser (see `LessonList.jsx` on the Lessons page); leave it off and the component renders as plain HTML.

## Backend

The booking notification worker (Java 21, Spring Boot, AWS Lambda) is in `backend/`. Run these
from the **`backend/` folder** (`surfira/backend/`), not from the repository root:

| What | Windows (Command Prompt or PowerShell) |
| --- | --- |
| Build and test | `.\mvnw.cmd verify` |
| Local run, sends nothing | `.\mvnw.cmd -pl notification-worker spring-boot:run "-Dspring-boot.run.profiles=dev"` |

Type the `.\` at the start: on many Windows computers the command line won't run a program from
the current folder without it. On macOS or Linux use `./mvnw` in place of `.\mvnw.cmd`.
Full instructions: [backend/README.md](backend/README.md#running-the-backend).
