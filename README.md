# surfira
SURFIRA is where the rhythm of the ocean meets mindful movement. Born from a love for the waves, our surf community is dedicated to guiding beginners and seasoned riders alike into deeper harmony with the sea.

## Website

The site is built with [Astro](https://astro.build). Every push to `main` deploys it to AWS Amplify
(`www.surfira.co`), and to GitHub Pages as a fallback. For the backend, see [backend/README.md](backend/README.md).

```sh
npm install      # once
npm run dev      # local preview at http://localhost:4321/surfira/
npm run build    # production build into dist/
```

Pages live in `src/pages/`, shared header and footer in `src/layouts/Layout.astro`, and colors and styles in `src/styles/global.css`.

### Using React

React components go in `src/components/` as `.jsx` files and can be used in any `.astro` page. Add `client:load` when a component needs to be interactive in the browser (see `LessonList.jsx` on the Lessons page); leave it off and the component renders as plain HTML.
