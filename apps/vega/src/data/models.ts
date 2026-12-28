export interface User {
  id: string;
  username: string;
  displayName: string;
  locale: string;
}

/** `Session` of docs/openapi.yaml, with the refresh token in the body. */
export interface Session {
  accessToken: string;
  refreshToken: string;
  user: User;
}

/** A sign-in waiting for a phone: the TV shows `userCode` and a QR code of `verificationUrl`. */
export interface DeviceLogin {
  deviceCode: string;
  userCode: string;
  verificationUrl: string;
  /** The same page without the code, to type by hand. */
  manualUrl: string;
  intervalMs: number;
}
