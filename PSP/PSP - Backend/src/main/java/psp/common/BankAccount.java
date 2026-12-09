package psp.common;

public final class BankAccount {

	private BankAccount() {}

	public static String normalize(String input) {
		if (input == null || input.isBlank()) {
			throw new IllegalArgumentException("Bank account number is required");
		}
		String s = input.trim().replace(" ", "");
		String digits = s;

		if (s.contains("-")) {
			String[] p = s.split("-", -1);
			if (p.length != 3 || p[0].length() != 3 || p[1].isEmpty() || p[1].length() > 13 || p[2].length() != 2) {
				throw new IllegalArgumentException("Bank account must look like XXX-XXXXXXXXXXXXX-XX");
			}
			digits = p[0] + "0".repeat(13 - p[1].length()) + p[1] + p[2];
		}

		if (!digits.matches("\\d{18}")) {
			throw new IllegalArgumentException("Bank account must have 18 digits");
		}
		if (mod97(digits) != 1) {
			throw new IllegalArgumentException("Bank account control number is not valid");
		}
		return digits;
	}

	public static String mask(String digits) {
		if (digits == null || digits.length() != 18) return null;
		return digits.substring(0, 3) + "-" + "*".repeat(9) + digits.substring(12, 16) + "-" + digits.substring(16);
	}

	private static int mod97(String digits) {
		int r = 0;
		for (char c : digits.toCharArray()) r = (r * 10 + (c - '0')) % 97;
		return r;
	}
}
