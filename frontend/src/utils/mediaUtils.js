export const MAX_UPLOAD_BYTES = 10 * 1024 * 1024;

const ALLOWED_MIME_EXTENSIONS = {
  'image/jpeg': ['jpg', 'jpeg'],
  'image/png': ['png'],
  'image/webp': ['webp'],
};

export function formatBytes(bytes) {
  if (bytes === null || bytes === undefined || Number.isNaN(Number(bytes))) {
    return '--';
  }
  const value = Number(bytes);
  if (value === 0) return '0 B';
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(2)} MB`;
  return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

export function validateClientImageFile(file) {
  if (!file) {
    return 'Please select an image file.';
  }
  if (file.size <= 0) {
    return 'File cannot be empty.';
  }
  if (file.size > MAX_UPLOAD_BYTES) {
    return 'File exceeds the 10 MiB maximum upload size.';
  }
  const mime = (file.type || '').toLowerCase();
  const allowedExts = ALLOWED_MIME_EXTENSIONS[mime];
  if (!allowedExts) {
    return 'Unsupported file format. Only JPEG, JPG, PNG, and WebP images are allowed.';
  }
  const dotIndex = file.name.lastIndexOf('.');
  if (dotIndex <= 0 || dotIndex >= file.name.length - 1) {
    return 'File name must include a valid extension (.jpg, .jpeg, .png, or .webp).';
  }
  const ext = file.name.slice(dotIndex + 1).toLowerCase();
  if (!allowedExts.includes(ext)) {
    return `File extension .${ext} does not match content type ${mime}.`;
  }
  return null;
}

export async function readFileHeaderBase64(file) {
  const slice = file.slice(0, 16);
  const buffer = await slice.arrayBuffer();
  const bytes = new Uint8Array(buffer);
  let binary = '';
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

export function mapMediaToViewItem(media) {
  return {
    ...media,
    url: media.previewUrl || media.url || '',
    originalSize: media.originalSize || formatBytes(media.originalSizeBytes),
    optimizedSize: media.compressedSizeBytes != null ? formatBytes(media.compressedSizeBytes) : null,
  };
}

export function sanitizeInternalRedirect(path) {
  if (typeof path !== 'string') {
    return null;
  }
  const trimmed = path.trim();
  if (!trimmed.startsWith('/') || trimmed.startsWith('//') || trimmed.includes('\\')) {
    return null;
  }
  return trimmed;
}

export function resolvePostAuthDestination(user, rawRedirectTarget) {
  const safeTarget = sanitizeInternalRedirect(rawRedirectTarget);
  const roleDefault = user?.role === 'PARTNER' ? '/partner' : '/explore';

  if (!safeTarget || safeTarget === '/login' || safeTarget === '/signup') {
    return roleDefault;
  }
  if (safeTarget.startsWith('/partner') && user?.role !== 'PARTNER') {
    return '/explore';
  }
  if (safeTarget.startsWith('/saved') && user?.role !== 'CUSTOMER') {
    return '/partner';
  }
  return safeTarget;
}

export const GLOBAL_QUOTA_EXCEEDED_MESSAGE =
  "We're sorry! CloudLens is currently operating with a limited storage capacity of 500 MB. We're working hard to improve your experience and expand our capacity. Please try uploading again later. Thank you for your understanding!";

export function isGlobalQuotaExceededError(err) {
  if (!err || err.status !== 409) {
    return false;
  }
  const message = (err.message || err.data?.message || '').toLowerCase();
  return message.includes('global storage quota exceeded');
}
