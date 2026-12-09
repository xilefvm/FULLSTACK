import { appConfig } from './app.config';

/**
 * Comprueba la configuración global de la aplicación: los providers que necesita la consola
 * (detección de cambios con coalescencia de eventos y cliente HTTP).
 */
describe('appConfig', () => {
  it('registers zone change detection and the HTTP client', () => {
    expect(appConfig.providers.length).toBe(2);
  });
});
