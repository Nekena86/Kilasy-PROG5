CREATE TABLE IF NOT EXISTS teacher
(
    id        BIGSERIAL PRIMARY KEY,
    reference VARCHAR(20)  NOT NULL UNIQUE,
    full_name VARCHAR(100) NOT NULL,
    email     VARCHAR(150) NOT NULL UNIQUE
);

CREATE TABLE IF NOT EXISTS student
(
    id        BIGSERIAL PRIMARY KEY,
    reference VARCHAR(20)  NOT NULL UNIQUE,
    full_name VARCHAR(100) NOT NULL,
    email     VARCHAR(150) NOT NULL UNIQUE,
    phone     VARCHAR(20),
    cohort    VARCHAR(20)
);

CREATE TABLE IF NOT EXISTS exercise
(
    id          BIGSERIAL PRIMARY KEY,
    teacher_id  BIGINT       NOT NULL REFERENCES teacher (id),
    title       VARCHAR(200) NOT NULL,
    description TEXT,
    max_points  NUMERIC(5, 2) NOT NULL DEFAULT 20,
    deadline    DATE,
    duration_minutes INTEGER CONSTRAINT exercise_duration_minutes_positive CHECK (duration_minutes > 0),
    created_at  TIMESTAMP    NOT NULL DEFAULT now()
);

ALTER TABLE exercise ALTER COLUMN deadline DROP NOT NULL;
ALTER TABLE exercise ADD COLUMN IF NOT EXISTS duration_minutes INTEGER
    CONSTRAINT exercise_duration_minutes_positive CHECK (duration_minutes > 0);

CREATE TABLE IF NOT EXISTS exercise_attempt
(
    exercise_id BIGINT NOT NULL REFERENCES exercise (id),
    student_id  BIGINT NOT NULL REFERENCES student (id),
    started_at  TIMESTAMP NOT NULL DEFAULT now(),
    PRIMARY KEY (exercise_id, student_id)
);

CREATE TABLE IF NOT EXISTS submission
(
    id           BIGSERIAL PRIMARY KEY,
    exercise_id  BIGINT    NOT NULL REFERENCES exercise (id),
    student_id   BIGINT    NOT NULL REFERENCES student (id),
    content      TEXT,
    repo_url     VARCHAR(300),
    submitted_at TIMESTAMP NOT NULL DEFAULT now(),
    time_used_seconds BIGINT,
    raw_points   NUMERIC(5, 2),
    feedback     TEXT,
    graded_at    TIMESTAMP,
    UNIQUE (exercise_id, student_id)
);

ALTER TABLE submission ADD COLUMN IF NOT EXISTS time_used_seconds BIGINT;
