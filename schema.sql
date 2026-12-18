CREATE TABLE users (
    user_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username text NOT NULL UNIQUE CHECK (btrim(username) <> ''),
    imported boolean NOT NULL DEFAULT false
);

CREATE TABLE tasks (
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
GRANT SELECT, INSERT, UPDATE(completed), DELETE ON tasks TO napominalka_app;
GRANT USAGE ON SCHEMA public TO napominalka_app;
