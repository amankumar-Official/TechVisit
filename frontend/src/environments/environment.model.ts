export interface AppEnvironment {
  readonly production: boolean;
  readonly appName: string;
  readonly apiBaseUrl: string;
  readonly shopTimeZone: string;
}
