-- One settled run per reference, including zero scores (proposed).
CREATE TABLE ox_quiz_run (
    run_id UUID NOT NULL PRIMARY KEY,
    uuid UUID NOT NULL,
    name VARCHAR(16) NOT NULL,
    score INT NOT NULL,
    finished_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY ox_personal (uuid, score DESC, finished_at, run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
