import { createClient } from '@supabase/supabase-js';
export const supabase = createClient(
  'https://rbaapbxwsejffmomiqgl.supabase.co',
  'sb_publishable_xAfwG92-iPeYEUONl4Zskw_xnaDo5Zv',
  { auth: { persistSession: true, autoRefreshToken: true, detectSessionInUrl: true, flowType: 'pkce' } }
);