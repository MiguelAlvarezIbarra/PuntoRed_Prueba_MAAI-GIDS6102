import 'package:flutter/services.dart';

final RegExp _controlCharsRe = RegExp(r'[\u0000-\u001F\u007F]');
final RegExp _htmlBracketsRe = RegExp(r'[<>]');
final RegExp _nonUnicodeLetterOrSpaceRe = RegExp(r'[^\p{L} ]', unicode: true);
final RegExp _multiSpaceRe = RegExp(r' {2,}');

/// Impide espacios al inicio, multiples espacios consecutivos (p. ej. "Miguel   Ibarra" -> "Miguel Ibarra"),
/// saltos de linea, etiquetas HTML y caracteres de control mientras el usuario escribe o pega texto.
class SingleSpaceTextFormatter extends TextInputFormatter {
  final bool lettersOnly;
  final int maxLength;

  SingleSpaceTextFormatter({
    this.lettersOnly = false,
    this.maxLength = 100,
  });

  @override
  TextEditingValue formatEditUpdate(
    TextEditingValue oldValue,
    TextEditingValue newValue,
  ) {
    var clean = newValue.text
        .replaceAll(_controlCharsRe, '')
        .replaceAll(RegExp(r'\s'), ' ');

    if (lettersOnly) {
      clean = clean.replaceAll(_nonUnicodeLetterOrSpaceRe, '');
    } else {
      clean = clean.replaceAll(_htmlBracketsRe, '');
    }

    clean = clean
        .replaceFirst(RegExp(r'^ +'), '')
        .replaceAll(_multiSpaceRe, ' ');

    if (clean.length > maxLength) {
      clean = clean.substring(0, maxLength);
    }

    if (clean == oldValue.text && newValue.text != oldValue.text) {
      return oldValue;
    }

    final delta = newValue.text.length - clean.length;
    final baseOffset = (newValue.selection.baseOffset - delta).clamp(0, clean.length);
    return TextEditingValue(
      text: clean,
      selection: TextSelection.collapsed(offset: baseOffset),
    );
  }
}

/// Bloquea cualquier espacio en blanco o caracter de control (ideal para correo, password de registro, CURP/RFC).
class NoWhitespaceFormatter extends TextInputFormatter {
  final int maxLength;
  final bool uppercase;
  final RegExp? denyPattern;

  NoWhitespaceFormatter({
    this.maxLength = 128,
    this.uppercase = false,
    this.denyPattern,
  });

  @override
  TextEditingValue formatEditUpdate(
    TextEditingValue oldValue,
    TextEditingValue newValue,
  ) {
    var clean = newValue.text
        .replaceAll(_controlCharsRe, '')
        .replaceAll(_htmlBracketsRe, '')
        .replaceAll(RegExp(r'\s+'), '');

    if (uppercase) {
      clean = clean.toUpperCase();
    }
    if (denyPattern != null) {
      clean = clean.replaceAll(denyPattern!, '');
    }
    if (clean.length > maxLength) {
      clean = clean.substring(0, maxLength);
    }
    if (clean == oldValue.text && newValue.text != oldValue.text) {
      return oldValue;
    }

    final baseOffset = newValue.selection.baseOffset.clamp(0, clean.length);
    return TextEditingValue(
      text: clean,
      selection: TextSelection.collapsed(offset: baseOffset),
    );
  }
}

/// Permite unicamente numeros decimales positivos con un punto decimal y hasta N decimales.
class DecimalInputFormatter extends TextInputFormatter {
  final int maxIntegerDigits;
  final int maxDecimalDigits;

  DecimalInputFormatter({
    this.maxIntegerDigits = 8,
    this.maxDecimalDigits = 2,
  });

  @override
  TextEditingValue formatEditUpdate(
    TextEditingValue oldValue,
    TextEditingValue newValue,
  ) {
    final normalized = newValue.text
        .replaceAll(',', '.')
        .replaceAll(RegExp(r'[^\d.]'), '');

    final dotIdx = normalized.indexOf('.');
    String clean;
    if (dotIdx == -1) {
      clean = normalized.length > maxIntegerDigits
          ? normalized.substring(0, maxIntegerDigits)
          : normalized;
    } else {
      var intPart = normalized.substring(0, dotIdx);
      if (intPart.length > maxIntegerDigits) {
        intPart = intPart.substring(0, maxIntegerDigits);
      }
      var decPart = normalized.substring(dotIdx + 1).replaceAll('.', '');
      if (decPart.length > maxDecimalDigits) {
        decPart = decPart.substring(0, maxDecimalDigits);
      }
      clean = '${intPart.isEmpty ? '0' : intPart}.$decPart';
    }

    final baseOffset = newValue.selection.baseOffset.clamp(0, clean.length);
    return TextEditingValue(
      text: clean,
      selection: TextSelection.collapsed(offset: baseOffset),
    );
  }
}
