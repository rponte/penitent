package io.github.rponte.penitent.internal.convert;

/**
 * Where a value is, as a refusal names it: a routine's parameter or return value, a block's parameter, an attribute
 * of an object type or a field of a record, or an element of a collection (decision 0002, #572). It was a
 * {@code String}, joined on every call whether a refusal named it or not; a {@code Where} of a parameter or an
 * attribute is made once, with the plan or the binding, and its text only when a refusal is shown.
 *
 * <p>Each {@code shown()} is the text the place had: the names are made consistent apart, as a change of the
 * messages.
 */
public sealed interface Where
		permits Where.Parameter, Where.ReturnValue, Where.BlockParameter, Where.Attribute, Where.Named, Where.Elements,
		Where.Element {

	/** As a refusal names the place: {@code P_ID of SHOP.PKG.F}, {@code element 2 of SHOP.NAMES_T}. */
	String shown();

	/**
	 * {@code where} itself, for an {@code index} below 0; otherwise its element at {@code index}, from 0,
	 * {@code where} being the {@link Elements} of a collection. A check is given the collection's and the index, and
	 * makes the element's only when it refuses it: made for each element, it cost a record each, which the JIT did
	 * not always remove (#573).
	 */
	static Where at(Where where, int index) {
		return index < 0 ? where : ((Elements) where).at(index);
	}

	/**
	 * A routine's parameter: {@code P_ID of SHOP.PKG.F}; or a block's scalar that declares its Oracle type (#602),
	 * {@code :t of the block of Iface.method}, which is checked as a routine's parameter of that type is.
	 */
	record Parameter(String name, String routine) implements Where {

		private static final String BLOCK = "the block of ";

		/** A block's placeholder {@code name}, of the block of {@code method}, as {@code Iface.method}. */
		public static Parameter ofBlock(String name, String method) {
			return new Parameter(":" + name, BLOCK + method);
		}

		/** Whether it is a block's placeholder, which has no routine of its own. */
		public boolean inBlock() {
			return routine.startsWith(BLOCK);
		}

		@Override
		public String shown() {
			return name + " of " + routine;
		}
	}

	/** A routine's return value: {@code the return value of SHOP.PKG.F}. */
	record ReturnValue(String routine) implements Where {

		@Override
		public String shown() {
			return "the return value of " + routine;
		}
	}

	/** A block's parameter, which has no routine: {@code parameter VALUE}. */
	record BlockParameter(String name) implements Where {

		@Override
		public String shown() {
			return "parameter " + name;
		}
	}

	/** An attribute of an object type, or a field of a record: {@code N of SHOP.ORDER_T}. */
	record Attribute(String name, String owner) implements Where {

		@Override
		public String shown() {
			return name + " of " + owner;
		}
	}

	/** A collection, by its type's name: {@code SHOP.NAMES_T}. */
	record Named(String name) implements Where {

		@Override
		public String shown() {
			return name;
		}
	}

	/**
	 * Any element of the collection {@code of}, as a refusal by the element's type names it, which holds for every
	 * element: {@code an element of SHOP.NAMES_T}, {@code an element of TAGS of SHOP.ORDER_T}.
	 */
	record Elements(Where of) implements Where {

		@Override
		public String shown() {
			return "an element of " + of.shown();
		}

		/** The element at {@code index}, from 0, as a refusal by its value names it. */
		public Element at(int index) {
			return new Element(of, index + 1);
		}
	}

	/**
	 * One element, by its position, from 1, as a refusal by its value names it: {@code element 2 of SHOP.NAMES_T}. Made
	 * only when it is refused.
	 */
	record Element(Where of, int position) implements Where {

		@Override
		public String shown() {
			return "element " + position + " of " + of.shown();
		}
	}
}
