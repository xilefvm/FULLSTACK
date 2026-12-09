/**
 * Configuración de Karma para los tests unitarios de Nominarix (frontend).
 *
 * <p>Genera la cobertura en tres formatos:
 * <ul>
 *   <li>{@code coverage/nominarix-frontend/index.html}: informe navegable para revisar línea a línea.</li>
 *   <li>{@code coverage/lcov.info}: formato LCOV que consume SonarQube.</li>
 *   <li>Resumen en texto por consola al terminar.</li>
 * </ul>
 * Ejecución: {@code npm test -- --code-coverage}
 */
const path = require('path');

module.exports = function (config) {
  config.set({
    basePath: '',
    frameworks: ['jasmine', '@angular-devkit/build-angular'],
    plugins: [
      require('karma-jasmine'),
      require('karma-chrome-launcher'),
      require('karma-jasmine-html-reporter'),
      require('karma-coverage'),
      require('@angular-devkit/build-angular/plugins/karma')
    ],
    client: {
      jasmine: {
        // Mantiene el orden aleatorio desactivado para que los fallos sean reproducibles
        random: false
      },
      clearContext: false
    },
    jasmineHtmlReporter: {
      suppressAll: true
    },
    coverageReporter: {
      dir: path.join(__dirname, 'coverage'),
      reporters: [
        { type: 'html', subdir: 'nominarix-frontend' },
        { type: 'lcov', subdir: '.' },
        { type: 'text-summary' }
      ],
      check: {
        global: {
          statements: 100,
          lines: 100,
          branches: 100,
          functions: 100
        }
      }
    },
    reporters: ['progress', 'kjhtml', 'coverage'],
    browsers: ['ChromeHeadless'],
    restartOnFileChange: false
  });
};
