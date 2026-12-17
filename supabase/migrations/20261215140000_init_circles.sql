-- UniHub 圈子后端：Supabase 初始化脚本
-- 用法：Supabase 控制台 → SQL Editor → New query → 全部粘贴 → Run
-- 与原 cloudbase/migrations/20261207193000_create_circles.sql 的表结构保持一致。

-- 1) 表结构 ---------------------------------------------------------------

CREATE TABLE IF NOT EXISTS public.circles_posts (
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
CREATE INDEX IF NOT EXISTS idx_circles_posts_created ON public.circles_posts (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_circles_posts_circle  ON public.circles_posts (circle);

CREATE TABLE IF NOT EXISTS public.circles_likes (
    id         BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id    BIGINT       NOT NULL,
    owner_id   TEXT         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_circles_likes UNIQUE (post_id, owner_id)
);
CREATE INDEX IF NOT EXISTS idx_circles_likes_post ON public.circles_likes (post_id);

CREATE TABLE IF NOT EXISTS public.circles_comments (
    id          BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id     BIGINT       NOT NULL,
    owner_id    TEXT         NOT NULL,
    author_name TEXT         NOT NULL DEFAULT '',
    content     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_circles_comments_post ON public.circles_comments (post_id, created_at DESC);

-- 2) RLS：anon key 可公开读写（本项目没有服务端中间层，身份靠客户端传 owner_id） ----

ALTER TABLE public.circles_posts    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.circles_likes    ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.circles_comments ENABLE ROW LEVEL SECURITY;

-- 幂等建策略：先 DROP 再 CREATE，重复执行本脚本不会报错
DROP POLICY IF EXISTS "circles_posts_select" ON public.circles_posts;
DROP POLICY IF EXISTS "circles_posts_insert" ON public.circles_posts;
DROP POLICY IF EXISTS "circles_posts_delete" ON public.circles_posts;
DROP POLICY IF EXISTS "circles_posts_update" ON public.circles_posts;
DROP POLICY IF EXISTS "circles_likes_select" ON public.circles_likes;
DROP POLICY IF EXISTS "circles_likes_insert" ON public.circles_likes;
DROP POLICY IF EXISTS "circles_likes_delete" ON public.circles_likes;
DROP POLICY IF EXISTS "circles_comments_select" ON public.circles_comments;
DROP POLICY IF EXISTS "circles_comments_insert" ON public.circles_comments;
DROP POLICY IF EXISTS "circles_comments_delete" ON public.circles_comments;

CREATE POLICY "circles_posts_select" ON public.circles_posts FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "circles_posts_insert" ON public.circles_posts FOR INSERT TO anon, authenticated WITH CHECK (true);
-- 删除靠 URL 过滤 ?id=eq.X&owner_id=eq.Y，RLS 放行；客户端持有 owner_id 即视为本人
CREATE POLICY "circles_posts_delete" ON public.circles_posts FOR DELETE TO anon, authenticated USING (true);
CREATE POLICY "circles_posts_update" ON public.circles_posts FOR UPDATE TO anon, authenticated USING (true) WITH CHECK (true);

CREATE POLICY "circles_likes_select" ON public.circles_likes FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "circles_likes_insert" ON public.circles_likes FOR INSERT TO anon, authenticated WITH CHECK (true);
CREATE POLICY "circles_likes_delete" ON public.circles_likes FOR DELETE TO anon, authenticated USING (true);

CREATE POLICY "circles_comments_select" ON public.circles_comments FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "circles_comments_insert" ON public.circles_comments FOR INSERT TO anon, authenticated WITH CHECK (true);
CREATE POLICY "circles_comments_delete" ON public.circles_comments FOR DELETE TO anon, authenticated USING (true);

-- 3) 授权：PostgREST 以 anon / authenticated 角色访问 -----------------------

GRANT USAGE ON SCHEMA public TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.circles_posts    TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.circles_likes    TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.circles_comments TO anon, authenticated;
GRANT USAGE, SELECT ON SEQUENCE public.circles_posts_id_seq    TO anon, authenticated;
GRANT USAGE, SELECT ON SEQUENCE public.circles_likes_id_seq    TO anon, authenticated;
GRANT USAGE, SELECT ON SEQUENCE public.circles_comments_id_seq TO anon, authenticated;

-- 4) Storage：图片 bucket --------------------------------------------------
-- 控制台另需：Storage → New bucket → 名称 circles → 勾 Public bucket。
-- 下面这段给 anon 读写权限；若上面已建好 bucket，本段可直接跑。

INSERT INTO storage.buckets (id, name, public)
VALUES ('circles', 'circles', true)
ON CONFLICT (id) DO UPDATE SET public = true;

DROP POLICY IF EXISTS "circles_storage_read" ON storage.objects;
DROP POLICY IF EXISTS "circles_storage_insert" ON storage.objects;
DROP POLICY IF EXISTS "circles_storage_delete" ON storage.objects;

CREATE POLICY "circles_storage_read" ON storage.objects
    FOR SELECT TO anon, authenticated USING (bucket_id = 'circles');
CREATE POLICY "circles_storage_insert" ON storage.objects
    FOR INSERT TO anon, authenticated WITH CHECK (bucket_id = 'circles');
CREATE POLICY "circles_storage_delete" ON storage.objects
    FOR DELETE TO anon, authenticated USING (bucket_id = 'circles');
