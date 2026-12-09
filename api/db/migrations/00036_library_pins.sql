-- +goose Up
CREATE TABLE library_pins (
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    library_id uuid NOT NULL REFERENCES libraries (id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, library_id)
);

CREATE INDEX library_pins_library_idx ON library_pins (library_id);

-- +goose Down
DROP TABLE library_pins;
