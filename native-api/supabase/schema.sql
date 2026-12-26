-- YouMotion Native API — schema Supabase Postgres.
-- Jalankan SEKALI di Supabase SQL Editor (project yang sama dengan YouMotion web).
-- Prinsip:
--  * PII (email, display name, payload share) hanya ciphertext AES-256-GCM.
--  * Lookup email/username/kode share lewat blind index HMAC, bukan plaintext.
--  * Password hanya hash Argon2id (PHC). Token sesi/email hanya SHA-256.
--  * RLS aktif + tanpa policy = anon/authenticated ditolak total.
--    Hanya service-role (secret di Worker) yang bisa akses.
--  * Tidak ada secret di file ini.

create extension if not exists pgcrypto;

create table if not exists public.ym_users (
  id uuid primary key,
  username text not null check (username ~ '^[A-Za-z0-9_.-]{3,32}$'),
  username_idx text not null unique,
  email_enc text not null,
  email_idx text not null unique,
  display_name_enc text,
  password_hash text not null check (password_hash like '$argon2id$%'),
  email_verified_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.ym_sessions (
  id uuid primary key,
  user_id uuid not null references public.ym_users(id) on delete cascade,
  family_id uuid not null,
  access_hash text not null unique,
  refresh_hash text not null unique,
  prev_refresh_hash text,
  rotated_at timestamptz,
  device text not null default '',
  access_expires_at timestamptz not null,
  refresh_expires_at timestamptz not null,
  revoked_at timestamptz,
  created_at timestamptz not null default now(),
  last_used_at timestamptz not null default now()
);
create index if not exists ym_sessions_user_idx on public.ym_sessions(user_id);
create index if not exists ym_sessions_family_idx on public.ym_sessions(family_id);
create index if not exists ym_sessions_prev_refresh_idx on public.ym_sessions(prev_refresh_hash);

create table if not exists public.ym_email_tokens (
  id uuid primary key,
  user_id uuid not null references public.ym_users(id) on delete cascade,
  purpose text not null check (purpose in ('verify', 'reset')),
  token_hash text not null unique,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);
create index if not exists ym_email_tokens_user_idx on public.ym_email_tokens(user_id, purpose);

create table if not exists public.ym_shares (
  id uuid primary key,
  user_id uuid not null references public.ym_users(id) on delete cascade,
  username text not null,
  code_hash text not null,
  title text not null check (char_length(title) <= 120),
  creator text not null default '' check (char_length(creator) <= 120),
  thumb text not null default '' check (thumb = '' or (thumb like 'https://%' and char_length(thumb) <= 2048)),
  payload_enc text not null,
  view_count bigint not null default 0,
  revoked_at timestamptz,
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  unique (user_id, code_hash)
);
create index if not exists ym_shares_user_idx on public.ym_shares(user_id, created_at desc);

create table if not exists public.ym_effect_packs (
  id text primary key check (id ~ '^[a-z0-9][a-z0-9-]{1,63}$'),
  version text not null,
  sha256 text not null check (sha256 ~ '^[0-9a-f]{64}$'),
  size_bytes bigint not null default 0,
  storage_url text not null check (storage_url like 'https://%'),
  active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.ym_rate_limits (
  key text primary key check (char_length(key) <= 200),
  window_start timestamptz not null,
  hit_count int not null default 0
);

-- Fixed-window rate limit atomik. Dipanggil Worker via RPC service-role.
create or replace function public.ym_rate_hit(p_key text, p_window_sec int, p_limit int)
returns table (allowed boolean, hit_count int, retry_after_sec int)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_now timestamptz := now();
  v_start timestamptz;
  v_count int;
begin
  insert into public.ym_rate_limits (key, window_start, hit_count)
  values (p_key, v_now, 1)
  on conflict (key) do update
    set hit_count = case
          when public.ym_rate_limits.window_start + make_interval(secs => p_window_sec) <= v_now
          then 1 else public.ym_rate_limits.hit_count + 1 end,
        window_start = case
          when public.ym_rate_limits.window_start + make_interval(secs => p_window_sec) <= v_now
          then v_now else public.ym_rate_limits.window_start end
  returning window_start, hit_count into v_start, v_count;

  return query select
    v_count <= p_limit,
    v_count,
    greatest(1, ceil(extract(epoch from
      (v_start + make_interval(secs => p_window_sec) - v_now))))::int);
end;
$$;

-- Bersihkan data kedaluwarsa (panggil manual / pg_cron bila tersedia).
create or replace function public.ym_cleanup()
returns void
language sql
security definer
set search_path = public
as $$
  delete from public.ym_sessions
   where refresh_expires_at < now() - interval '7 days'
      or (revoked_at is not null and revoked_at < now() - interval '7 days');
  delete from public.ym_email_tokens where expires_at < now() - interval '7 days';
  delete from public.ym_rate_limits where window_start < now() - interval '2 days';
  delete from public.ym_shares
   where expires_at is not null and expires_at < now() - interval '30 days';
$$;

-- Kunci total untuk anon/authenticated; service-role melewati RLS.
alter table public.ym_users enable row level security;
alter table public.ym_sessions enable row level security;
alter table public.ym_email_tokens enable row level security;
alter table public.ym_shares enable row level security;
alter table public.ym_effect_packs enable row level security;
alter table public.ym_rate_limits enable row level security;

revoke all on public.ym_users, public.ym_sessions, public.ym_email_tokens,
  public.ym_shares, public.ym_effect_packs, public.ym_rate_limits
  from anon, authenticated;
revoke all on function public.ym_rate_hit(text, int, int) from public, anon, authenticated;
revoke all on function public.ym_cleanup() from public, anon, authenticated;
grant execute on function public.ym_rate_hit(text, int, int) to service_role;
grant execute on function public.ym_cleanup() to service_role;

-- Contoh isi effect-pack (ganti nilai, jangan commit URL bertanda tangan):
-- insert into public.ym_effect_packs (id, version, sha256, size_bytes, storage_url)
-- values ('pack-blur', '1.0.0', '<sha256-hex-64>', 123456, 'https://<storage>/pack-blur.json')
-- on conflict (id) do update set version = excluded.version, sha256 = excluded.sha256,
--   size_bytes = excluded.size_bytes, storage_url = excluded.storage_url,
--   active = true, updated_at = now();
