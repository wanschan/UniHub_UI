-- UniHub 用户资料：昵称 + 自定义头像（与 20261215140000_init_circles.sql 配套）
-- 用法：Supabase 控制台 → SQL Editor → New query → 全部粘贴 → Run
-- 本脚本可重复执行。

-- 1) 表结构 ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.profiles (
    owner_id     TEXT         PRIMARY KEY,
    display_name TEXT         NOT NULL DEFAULT '',
    avatar_url   TEXT         NOT NULL DEFAULT '',
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_profiles_display_name ON public.profiles (display_name);

-- 2) RLS：与 circles_posts 一致，anon key 公开读写（本项目没有服务端中间层） ----
ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "profiles_select" ON public.profiles;
DROP POLICY IF EXISTS "profiles_insert" ON public.profiles;
DROP POLICY IF EXISTS "profiles_update" ON public.profiles;
DROP POLICY IF EXISTS "profiles_delete" ON public.profiles;

CREATE POLICY "profiles_select" ON public.profiles FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "profiles_insert" ON public.profiles FOR INSERT TO anon, authenticated WITH CHECK (true);
CREATE POLICY "profiles_update" ON public.profiles FOR UPDATE TO anon, authenticated USING (true) WITH CHECK (true);
CREATE POLICY "profiles_delete" ON public.profiles FOR DELETE TO anon, authenticated USING (true);

-- 3) 授权 -----------------------------------------------------------------
GRANT USAGE ON SCHEMA public TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.profiles TO anon, authenticated;

-- 4) Storage：头像 bucket --------------------------------------------------
-- 控制台另需：Storage → New bucket → 名称 avatars → 勾 Public bucket。
-- 下面这段给 anon 读写权限；若上面已建好 bucket，本段可直接跑。

INSERT INTO storage.buckets (id, name, public)
VALUES ('avatars', 'avatars', true)
ON CONFLICT (id) DO UPDATE SET public = true;

DROP POLICY IF EXISTS "avatars_storage_read" ON storage.objects;
DROP POLICY IF EXISTS "avatars_storage_insert" ON storage.objects;
DROP POLICY IF EXISTS "avatars_storage_update" ON storage.objects;
DROP POLICY IF EXISTS "avatars_storage_delete" ON storage.objects;

CREATE POLICY "avatars_storage_read" ON storage.objects
    FOR SELECT TO anon, authenticated USING (bucket_id = 'avatars');
CREATE POLICY "avatars_storage_insert" ON storage.objects
    FOR INSERT TO anon, authenticated WITH CHECK (bucket_id = 'avatars');
CREATE POLICY "avatars_storage_update" ON storage.objects
    FOR UPDATE TO anon, authenticated USING (bucket_id = 'avatars') WITH CHECK (bucket_id = 'avatars');
CREATE POLICY "avatars_storage_delete" ON storage.objects
    FOR DELETE TO anon, authenticated USING (bucket_id = 'avatars');
