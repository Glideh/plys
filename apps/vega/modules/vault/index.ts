import {TurboModuleRegistry, type KeplerTurboModule} from '@amazon-devices/keplerscript-turbomodule-api';

/** One secret, encrypted with a key that never leaves the KeyVault of the device. */
export interface Vault extends KeplerTurboModule {
  /** An object without `value` when nothing is saved. */
  read(): Promise<{value?: string}>;
  save(value: string): Promise<void>;
  /** Deletes the secret and its key. */
  clear(): Promise<void>;
}

export const vault = TurboModuleRegistry.getEnforcing<Vault>('PlysVault');
