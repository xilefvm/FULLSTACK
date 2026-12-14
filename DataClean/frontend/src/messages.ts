// Server error texts, translated for the Spanish interface.
// The API answers in English; the interface is in Spanish.
const serverMessages: Record<string, string> = {
  'A cross-column rule type must be ORDER or SUM': 'El tipo de regla entre columnas debe ser ORDER o SUM.',
  'Cross-column rules must name existing columns': 'Las reglas entre columnas deben usar columnas que existan en el esquema.',
  'An ORDER rule compares two different DATE, INTEGER or DECIMAL columns of the same type': 'ORDER compara dos columnas distintas de fecha, entero o decimal del mismo tipo.',
  'A SUM rule needs an INTEGER or DECIMAL total column': 'SUM necesita una columna total de tipo entero o decimal.',
  'SUM parts must be different INTEGER or DECIMAL columns, other than the total': 'Las partes de SUM deben ser columnas enteras o decimales distintas, y no la del total.',
  'A SUM rule needs between 1 and 20 part columns': 'SUM necesita entre 1 y 20 columnas de partes.',
  'A schema allows at most 20 cross-column rules': 'Un esquema admite como máximo 20 reglas entre columnas.',
  'Each cross-column rule needs a type': 'Cada regla entre columnas necesita un tipo.',
  'Schema version not found': 'Esa versión del esquema no está registrada. Guárdala en «Esquemas versionados» o pulsa «Ejecutar ejemplo».',
  'This schema version is immutable': 'Esa versión ya existe con otra definición y no se puede modificar. Usa un número de versión nuevo.',
  'Run not found': 'No se encontró la ejecución.',
  'Dataset file is empty': 'El archivo está vacío.',
  'Sheet must be a valid Excel sheet name': 'Indica un nombre de hoja de Excel válido (hasta 31 caracteres).',
  'Fixed-width format requires a start and length on every column': 'El formato de ancho fijo necesita posición y longitud en todas las columnas.',
  'Fixed-width files need a start and length on every column': 'Los ficheros de ancho fijo necesitan posición y longitud en todas las columnas.',
  'XML files need column names that are valid XML element names': 'Los ficheros XML necesitan nombres de columna válidos como elementos XML (sin espacios ni acentos).',
  'Start and length must be declared together': 'La posición inicial y la longitud deben indicarse juntas.',
  'Start position must be between 1 and 10000': 'La posición inicial debe estar entre 1 y 10.000.',
  'Length must be between 1 and 10000': 'La longitud debe estar entre 1 y 10.000.',
  'Malformed XML': 'El XML no es válido o contiene declaraciones no permitidas.',
  'XML records nest more than two levels deep': 'Los registros XML solo pueden tener dos niveles: registro y campos.',
  'Malformed JSON array': 'El array JSON no es válido.',
  'Expected a JSON array of objects': 'Se esperaba un array JSON de objetos.',
  'Malformed or unsupported XLS workbook': 'El libro de Excel .xls está dañado o no es compatible.',
  'Limit must be between 1 and 100': 'El límite debe estar entre 1 y 100.',
  'Results are available after successful processing': 'Los resultados estarán disponibles cuando la ejecución termine correctamente.',
  'Retained rows have expired': 'Las filas conservadas han caducado.',
  'Completed run with retained records required': 'Para corregir hace falta una ejecución completada con filas conservadas.',
  'The corrected JSONL exceeds 20 MiB': 'El archivo corregido supera los 20 MiB.',
  'Row retention was not requested': 'En esta ejecución no se pidió conservar las filas.',
  'Run is not a correction': 'Esta ejecución no es una corrección.',
  'Unknown record partition': 'Tipo de descarga desconocido.',
  'An edited cell appears more than once': 'Has editado la misma celda más de una vez.',
  'An edited row does not exist': 'Una de las filas editadas no existe.',
  'Only rejected rows can be edited': 'Solo se pueden editar filas rechazadas.',
  'Submit between 1 and 1000 cell edits': 'Envía entre 1 y 1.000 cambios.',
  'Each edit requires a row, a known column and a value of up to 4096 characters': 'Cada cambio necesita una fila, una columna del esquema y un valor de hasta 4.096 caracteres.',
  'A schema requires between 1 and 100 columns': 'El esquema debe tener entre 1 y 100 columnas.',
  'Column names must be unique': 'Los nombres de columna no se pueden repetir.',
  'Column names must have 1 to 128 characters, without outer spaces or control characters': 'Los nombres de columna deben tener entre 1 y 128 caracteres, sin espacios al principio o al final.',
  'Decimal input separator requires a DECIMAL column and comma or dot': 'El separador decimal solo se admite en columnas DECIMAL y debe ser coma o punto.',
  'Delimiter must be comma, semicolon, tab or pipe': 'El delimitador debe ser coma, punto y coma, tabulador o barra vertical (|).',
  'Every column needs a type': 'Cada columna necesita un tipo.',
  'Format requires a STRING column': 'El formato solo se admite en columnas STRING.',
  'INTEGER bounds must be integers': 'Los límites de una columna INTEGER deben ser enteros.',
  'Invalid allowed values': 'Los valores permitidos no son válidos (máx. 100, sin vacíos ni espacios exteriores).',
  'Invalid column length constraints': 'Las longitudes mínima y máxima de la columna no son válidas.',
  'Invalid default value': 'El valor predeterminado no es válido.',
  'Minimum must not exceed maximum': 'El mínimo no puede superar al máximo.',
  'Names must start with a letter and use up to 64 ASCII letters, digits, underscores or hyphens': 'Los nombres deben empezar por una letra y usar hasta 64 letras ASCII, dígitos, guiones o guiones bajos.',
  'Numeric bounds require INTEGER or DECIMAL': 'Mínimo y máximo solo se admiten en columnas INTEGER o DECIMAL.',
  'Version must be positive': 'La versión debe ser un número positivo.',
  'Header does not match the schema': 'La cabecera del archivo no coincide con las columnas del esquema.',
  'Malformed UTF-8 CSV or invalid header': 'El CSV no es UTF-8 válido o su cabecera es incorrecta.',
  'Malformed UTF-8 JSONL': 'El JSONL no es UTF-8 válido.',
  'Malformed or unsupported XLSX workbook': 'El libro de Excel está dañado o no es compatible.',
  'Requested XLSX sheet does not exist': 'La hoja de Excel indicada no existe.',
  'XLSX contains too many ZIP entries': 'El archivo de Excel contiene demasiadas entradas internas.',
  'XLSX exceeds 32 MiB after decompression': 'El archivo de Excel supera los 32 MiB descomprimido.',
  'XLSX has no sheets': 'El archivo de Excel no tiene hojas.',
  'XLSX header must contain column names as text': 'La cabecera del Excel debe contener los nombres de columna como texto.',
  'XLSX must have a header on row 1': 'El Excel debe tener la cabecera en la fila 1.',
  'Validation could not be completed': 'No se pudo completar la validación.',
  'Validation could not be launched': 'No se pudo iniciar la validación.',
};
const serverPatterns: [RegExp, (match: RegExpMatchArray) => string][] = [
  [/^Header does not match the schema\.(?: Missing columns: (.+?)\.)?(?: Unexpected columns: (.+?)\.)?$/, m =>
    'La cabecera del archivo no coincide con el esquema.'
    + (m[1] ? ` Faltan las columnas: ${m[1]}.` : '')
    + (m[2] ? ` Sobran o no se reconocen: ${m[2]}.` : '')],
  [/^Default value fails rules for column (.+)$/, m => `El valor predeterminado no cumple las reglas de la columna ${m[1]}.`],
  [/^Expected a JSON object on line (\d+)$/, m => `Se esperaba un objeto JSON en la línea ${m[1]}.`],
  [/^Expected a JSON object at array position (\d+)$/, m => `Se esperaba un objeto JSON en la posición ${m[1]} del array.`],
  [/^Fixed-width columns overlap: (.+) and (.+)$/, m => `Las columnas de ancho fijo «${m[1]}» y «${m[2]}» se solapan.`],
  [/^Malformed JSON on line (\d+)$/, m => `JSON mal formado en la línea ${m[1]}.`],
  [/^XLSX formula on worksheet row (\d+)$/, m => `Hay una fórmula en la fila ${m[1]} de la hoja. Conviértela en valor.`],
  [/^Row (\d+) has a structural error; correct the source file first$/, m => `La fila ${m[1]} tiene un error de estructura; corrige primero el archivo de origen.`],
];

export function translate(message: string): string {
  const known = serverMessages[message];
  if (known) return known;
  for (const [pattern, render] of serverPatterns) {
    const match = message.match(pattern);
    if (match) return render(match);
  }
  return '';
}
