create table if not exists public.transactions (
    user_id uuid not null references auth.users (id) on delete cascade,
    client_id uuid not null,
    amount_minor bigint not null,
    currency text not null,
    kind text not null check (kind in ('EXPENSE', 'INCOME', 'TRANSFER')),
    category_id text not null,
    merchant text not null default '',
    note text not null default '',
    at_millis bigint not null,
    status text not null default 'POSTED',
    is_deleted boolean not null default false,
    updated_at bigint not null,
    primary key (user_id, client_id)
);

alter table public.transactions enable row level security;

drop policy if exists "Users manage their own transactions" on public.transactions;
create policy "Users manage their own transactions"
    on public.transactions
    for all
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

create index if not exists transactions_user_updated
    on public.transactions (user_id, updated_at);

create table if not exists public.budgets (
    user_id uuid not null references auth.users (id) on delete cascade,
    category_id text not null,
    limit_minor bigint not null check (limit_minor >= 0),
    updated_at bigint not null,
    primary key (user_id, category_id)
);

alter table public.budgets enable row level security;

drop policy if exists "Users manage their own budgets" on public.budgets;
create policy "Users manage their own budgets"
    on public.budgets
    for all
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

create table if not exists public.user_preferences (
    user_id uuid not null references auth.users (id) on delete cascade,
    preference_key text not null check (
        preference_key in ('currency', 'cycleStartDay', 'salaryDay', 'salaryMinor')
    ),
    preference_value text not null,
    updated_at bigint not null,
    primary key (user_id, preference_key)
);

alter table public.user_preferences enable row level security;

drop policy if exists "Users manage their own preferences" on public.user_preferences;
create policy "Users manage their own preferences"
    on public.user_preferences
    for all
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

create table if not exists public.merchant_rules (
    user_id uuid not null references auth.users (id) on delete cascade,
    normalized_merchant text not null,
    category_id text not null,
    updated_at bigint not null,
    primary key (user_id, normalized_merchant)
);

alter table public.merchant_rules enable row level security;

drop policy if exists "Users manage their own merchant rules" on public.merchant_rules;
create policy "Users manage their own merchant rules"
    on public.merchant_rules
    for all
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

create table if not exists public.ai_usage (
    user_id uuid not null references auth.users (id) on delete cascade,
    usage_day date not null,
    request_count integer not null default 0,
    primary key (user_id, usage_day)
);

alter table public.ai_usage enable row level security;

create or replace function public.consume_ai_request()
returns boolean
language plpgsql
security definer
set search_path = public, auth
as $$
declare
    current_user_id uuid := auth.uid();
begin
    if current_user_id is null then
        return false;
    end if;

    insert into public.ai_usage as current_usage (user_id, usage_day, request_count)
    values (current_user_id, current_date, 1)
    on conflict (user_id, usage_day)
    do update set request_count = current_usage.request_count + 1
    where current_usage.request_count < 1000;

    return found;
end;
$$;

revoke all on function public.consume_ai_request() from public, anon;
grant execute on function public.consume_ai_request() to authenticated;
