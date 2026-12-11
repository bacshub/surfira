import { useState } from 'react';
import LessonCard from './LessonCard.jsx';

// An interactive React component: visitors can filter lessons by level.
export default function LessonList({ lessons, contactHref }) {
  const levels = ['All', ...new Set(lessons.map((l) => l.level))];
  const [level, setLevel] = useState('All');
  const shown = level === 'All' ? lessons : lessons.filter((l) => l.level === level);

  return (
    <>
      <div className="filters" role="group" aria-label="Filter by level">
        {levels.map((l) => (
          <button key={l} type="button" aria-pressed={l === level} onClick={() => setLevel(l)}>
            {l}
          </button>
        ))}
      </div>
      <div className="grid">
        {shown.map((lesson) => (
          <LessonCard key={lesson.name} lesson={lesson} contactHref={contactHref} />
        ))}
      </div>
    </>
  );
}
