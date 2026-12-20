-- UniHub 资料库后端：Supabase 初始化脚本
-- 用法：Supabase 控制台 → SQL Editor → New query → 全部粘贴 → Run
-- 对应客户端：Android data/LibraryRemote.kt + data/LibraryStore.kt
-- 与 circles 一样不做服务端鉴权：身份靠客户端传 owner_id，删除用 URL 过滤 owner_id 校验本人。

-- 1) 表结构 ---------------------------------------------------------------

CREATE TABLE IF NOT EXISTS public.library_items (
    id          TEXT         PRIMARY KEY,
    category    TEXT         NOT NULL,
    title       TEXT         NOT NULL,
    description TEXT         NOT NULL DEFAULT '',
    file_name   TEXT         NOT NULL,
    file_url    TEXT         NOT NULL,
    size        BIGINT       NOT NULL DEFAULT 0,
    uploader    TEXT         NOT NULL DEFAULT '',
    owner_id    TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_library_items_created  ON public.library_items (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_library_items_category ON public.library_items (category);

-- 2) RLS ------------------------------------------------------------------

ALTER TABLE public.library_items ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "library_items_select" ON public.library_items;
DROP POLICY IF EXISTS "library_items_insert" ON public.library_items;
DROP POLICY IF EXISTS "library_items_update" ON public.library_items;
DROP POLICY IF EXISTS "library_items_delete" ON public.library_items;

CREATE POLICY "library_items_select" ON public.library_items FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "library_items_insert" ON public.library_items FOR INSERT TO anon, authenticated WITH CHECK (true);
CREATE POLICY "library_items_update" ON public.library_items FOR UPDATE TO anon, authenticated USING (true) WITH CHECK (true);
CREATE POLICY "library_items_delete" ON public.library_items FOR DELETE TO anon, authenticated USING (true);

-- 3) 授权 -----------------------------------------------------------------

GRANT USAGE ON SCHEMA public TO anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.library_items TO anon, authenticated;

-- 4) Storage：资料文件 bucket ----------------------------------------------
-- 控制台另需：Storage → New bucket → 名称 library → 勾 Public bucket。
-- 下面这段也会幂等建 bucket 并给 anon 读写权限。

INSERT INTO storage.buckets (id, name, public)
VALUES ('library', 'library', true)
ON CONFLICT (id) DO UPDATE SET public = true;

DROP POLICY IF EXISTS "library_storage_read"   ON storage.objects;
DROP POLICY IF EXISTS "library_storage_insert" ON storage.objects;
DROP POLICY IF EXISTS "library_storage_delete" ON storage.objects;

CREATE POLICY "library_storage_read" ON storage.objects
    FOR SELECT TO anon, authenticated USING (bucket_id = 'library');
CREATE POLICY "library_storage_insert" ON storage.objects
    FOR INSERT TO anon, authenticated WITH CHECK (bucket_id = 'library');
CREATE POLICY "library_storage_delete" ON storage.objects
    FOR DELETE TO anon, authenticated USING (bucket_id = 'library');
