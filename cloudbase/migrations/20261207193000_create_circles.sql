CREATE TABLE IF NOT EXISTS circles_posts (
    id            BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id      TEXT         NOT NULL,
    author_name   TEXT         NOT NULL DEFAULT '',
    circle        TEXT         NOT NULL,
    content       TEXT         NOT NULL,
    images        JSONB        NOT NULL DEFAULT '[]'::jsonb,
    like_count    INTEGER      NOT NULL DEFAULT 0,
    comment_count INTEGER      NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_circles_posts_created ON circles_posts (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_circles_posts_circle ON circles_posts (circle);
CREATE TABLE IF NOT EXISTS circles_likes (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id    BIGINT       NOT NULL,
    owner_id   TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_circles_likes UNIQUE (post_id, owner_id)
);
CREATE INDEX IF NOT EXISTS idx_circles_likes_post ON circles_likes (post_id);
CREATE TABLE IF NOT EXISTS circles_comments (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id    BIGINT       NOT NULL,
    owner_id   TEXT         NOT NULL,
    author_name TEXT        NOT NULL DEFAULT '',
    content    TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_circles_comments_post ON circles_comments (post_id, created_at DESC);
