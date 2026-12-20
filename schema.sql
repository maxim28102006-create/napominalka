CREATE TABLE users (
    user_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username text NOT NULL UNIQUE CHECK (btrim(username) <> ''),
    imported boolean NOT NULL DEFAULT false
);

CREATE TABLE tasks (
    last_reminder date,
    task_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(user_id),
    note text NOT NULL CHECK (btrim(note) <> ''),
    schedule text NOT NULL DEFAULT '',
    completed boolean NOT NULL DEFAULT false
);

CREATE INDEX tasks_owner ON tasks(user_id, task_id);
CREATE TABLE task_completions (
    task_id bigint REFERENCES tasks(task_id) ON DELETE CASCADE,
    occurrence_date date NOT NULL,
    completed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (task_id, occurrence_date)
);
GRANT SELECT, INSERT, DELETE ON task_completions TO napominalka_app;
GRANT SELECT, INSERT, UPDATE(imported) ON users TO napominalka_app;
GRANT SELECT, INSERT, UPDATE(completed, note, schedule), DELETE ON tasks TO napominalka_app;
GRANT UPDATE(last_reminder) ON tasks TO napominalka_app;
GRANT USAGE ON SCHEMA public TO napominalka_app;

CREATE TABLE IF NOT EXISTS undated_reminders (
    task_id bigint REFERENCES tasks(task_id) ON DELETE CASCADE,
    sent_on date NOT NULL,
    PRIMARY KEY (task_id, sent_on)
);
GRANT SELECT, INSERT ON undated_reminders TO napominalka_app;
INSERT INTO undated_reminders SELECT task_id, last_reminder FROM tasks
WHERE schedule='' AND last_reminder IS NOT NULL ON CONFLICT DO NOTHING;

CREATE TABLE IF NOT EXISTS task_edits (
    task_id bigint REFERENCES tasks(task_id) ON DELETE CASCADE,
    original_day date NOT NULL,
    event_time timestamp NOT NULL,
    title text NOT NULL,
    PRIMARY KEY (task_id, original_day)
);
GRANT SELECT, INSERT, UPDATE, DELETE ON task_edits TO napominalka_app;
ALTER TABLE task_edits ADD COLUMN IF NOT EXISTS cancelled boolean NOT NULL DEFAULT false;
