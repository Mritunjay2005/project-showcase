export type ErrorCode =
  | 'INVALID_PAYLOAD'
  | 'WORKSPACE_NOT_FOUND'
  | 'WORKSPACE_LIMIT'
  | 'TAB_LIMIT'
  | 'STORAGE_FULL'
  | 'EMPTY_WINDOW'
  | 'UNSUPPORTED_URL'
  | 'NOTHING_TO_DO'
  | 'IMPORT_FAILED'
  | 'INTERNAL';

export class AppError extends Error {
  readonly code: ErrorCode;

  constructor(code: ErrorCode, message: string) {
    super(message);
    this.name = 'AppError';
    this.code = code;
  }
}

export interface ErrorInfo {
  code: ErrorCode;
  message: string;
}

export function toErrorInfo(error: unknown): ErrorInfo {
  if (error instanceof AppError) {
    return { code: error.code, message: error.message };
  }
  const message = error instanceof Error ? error.message : String(error);
  return { code: 'INTERNAL', message: message || 'Something went wrong.' };
}
