export default function LessonCard({ lesson }) {
  return (
    <div className="card">
      <h3>{lesson.name}</h3>
      <p className="muted">
        {lesson.level} · {lesson.duration}
      </p>
      <p>{lesson.text}</p>
      <p className="price">{lesson.price}</p>
      <a className="btn" href={lesson.href}>
        Book
      </a>
    </div>
  );
}
