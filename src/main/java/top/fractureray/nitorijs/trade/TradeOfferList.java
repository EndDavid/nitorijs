package top.fractureray.nitorijs.trade;

import java.util.ArrayList;

/**
 * Mutable board handed to {@code GL.trade}. Extends {@link ArrayList} so Rhino exposes it as a JS
 * list-like object (index access, {@code size()}, {@code forEach}); scripts normally mutate the
 * {@link TradeOfferView} elements rather than the list itself.
 */
public class TradeOfferList extends ArrayList<TradeOfferView> {

	public TradeOfferView findById(String id) {
		for (var view : this) {
			if (view.getId().equals(id)) {
				return view;
			}
		}
		return null;
	}

	public boolean removeById(String id) {
		for (int i = 0; i < size(); i++) {
			if (get(i).getId().equals(id)) {
				remove(i);
				return true;
			}
		}
		return false;
	}

}
