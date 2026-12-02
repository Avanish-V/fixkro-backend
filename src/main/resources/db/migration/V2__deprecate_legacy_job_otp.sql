-- Safely remove legacy job OTP columns on job_assigning and archive/drop legacy job_otps table
ALTER TABLE job_assigning DROP COLUMN IF EXISTS otp;
ALTER TABLE job_assigning DROP COLUMN IF EXISTS otp_expiry;

DROP TABLE IF EXISTS job_otps;
