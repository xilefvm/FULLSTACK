import {expect, test} from '@playwright/test';

test.describe('acceso a la API', () => {
  test('sin credenciales la API responde 401', async ({baseURL}) => {
    // Plain fetch sends no credentials; Playwright's request clients inherit the configured ones.
    const response = await fetch(new URL('/api/schemas', baseURL));
    expect(response.status).toBe(401);
  });
});

test.describe('panel', () => {
  test('carga la portada con las secciones principales', async ({page}) => {
    await page.goto('/');
    await expect(page.getByRole('heading', {name: 'Validación de archivos'})).toBeVisible();
    await expect(page.getByRole('heading', {name: 'Historial de ejecuciones'})).toBeVisible();
    await expect(page.getByRole('heading', {name: 'Esquemas versionados'})).toBeVisible();
  });

  test('Ejecutar ejemplo valida la muestra y muestra los contadores esperados', async ({page}) => {
    await page.goto('/');
    await page.getByRole('button', {name: 'Ejecutar ejemplo'}).click();

    // Exact label match: a substring match would make "Válidas" also match "Inválidas".
    const metric = (label: string) => page.locator('.metrics div', {has: page.getByText(label, {exact: true})}).locator('dd');
    await expect(metric('Procesadas')).toHaveText('4', {timeout: 60_000});
    await expect(metric('Válidas')).toHaveText('2');
    await expect(metric('Inválidas')).toHaveText('2');
    await expect(page.getByRole('link', {name: 'Descargar incidencias CSV'})).toBeVisible();
  });

  test('un esquema que no existe muestra un aviso comprensible', async ({page}) => {
    await page.goto('/');
    await page.locator('input[name=schemaName]').fill('no-existe');
    await page.locator('input[name=schemaVersion]').fill('99');
    await page.locator('#input-file').setInputFiles({
      name: 'muestra.csv',
      mimeType: 'text/csv',
      buffer: Buffer.from('id\n1\n'),
    });
    await page.getByRole('button', {name: 'Iniciar validación'}).click();
    await expect(page.getByText('no está registrado')).toBeVisible();
  });

  test('una cabecera incorrecta muestra la causa en español', async ({page}) => {
    // Seed the schema the demo uses so the only failure left is the file's own content.
    await page.goto('/');
    await page.getByRole('button', {name: 'Ejecutar ejemplo'}).click();
    await expect(page.locator('.metrics div', {hasText: 'Procesadas'}).locator('dd')).toHaveText('4', {timeout: 60_000});

    await page.locator('input[name=schemaName]').fill('customers');
    await page.locator('input[name=schemaVersion]').fill('1');
    await page.locator('select[name=format]').selectOption('CSV');
    await page.locator('#input-file').setInputFiles({
      name: 'cabecera-mala.csv',
      mimeType: 'text/csv',
      buffer: Buffer.from('nombre,apellido\nAna,Lopez\n'),
    });
    await page.getByRole('button', {name: 'Iniciar validación'}).click();
    await expect(page.locator('.metrics')).toBeVisible();
    await expect(page.getByText('La cabecera del archivo no coincide con el esquema.')).toBeVisible({timeout: 60_000});
  });
});
