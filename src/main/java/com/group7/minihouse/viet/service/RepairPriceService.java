package com.group7.minihouse.viet.service;

import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.shared.entity.IncidentCategory;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.viet.entity.RepairPrice;
import com.group7.minihouse.viet.repository.IncidentCategoryRepository;
import com.group7.minihouse.viet.repository.RepairPriceRepository;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RepairPriceService {
    private final RepairPriceRepository prices;
    private final IncidentCategoryRepository categories;
    private final ActivityLogService activityLogs;

    public RepairPriceService(RepairPriceRepository prices, IncidentCategoryRepository categories,
                              ActivityLogService activityLogs) {
        this.prices = prices;
        this.categories = categories;
        this.activityLogs = activityLogs;
    }

    public record PriceInput(Integer categoryId, String name, BigDecimal unitPrice, String unit, String payer) {}
    public record PriceView(Integer priceId, Integer categoryId, String categoryCode, String categoryName,
                            boolean categoryActive, String name, BigDecimal unitPrice, String unit,
                            String payer, boolean active) {
        static PriceView from(RepairPrice p) {
            IncidentCategory c = p.getCategory();
            return new PriceView(p.getPriceId(), c.getCategoryId(), c.getCategoryCode(), c.getCategoryName(),
                    Boolean.TRUE.equals(c.getIsActive()), p.getName(), p.getUnitPrice(), p.getUnit(), p.getPayer(), p.isActive());
        }
    }

    public record Selection(Integer priceId, BigDecimal quantity, BigDecimal unitPrice) {}
    public record PricedItem(Integer priceId, String name, BigDecimal unitPrice, String unit, String payer,
                             BigDecimal quantity, BigDecimal subtotal) {}

    @Transactional(readOnly = true)
    public List<PriceView> catalog(boolean includeHidden) {
        return prices.catalog(includeHidden).stream().map(PriceView::from).toList();
    }

    @Transactional
    public PriceView save(Integer id, PriceInput input, Integer actorId, String ip) {
        if (input == null || input.categoryId() == null) {
            throw new BusinessException("Chọn nhóm sự cố");
        }
        IncidentCategory category = categories.findById(input.categoryId())
                .filter(c -> "INCIDENT".equals(c.getCategoryType()))
                .orElseThrow(() -> BusinessException.notFound("Nhóm sự cố"));
        String name = VietSupport.blankToNull(input.name());
        BigDecimal amount = input.unitPrice();
        if (name == null || name.length() > 120) {
            throw new BusinessException("Nhập tên hạng mục tối đa 120 ký tự");
        }
        if (amount == null || amount.signum() < 0 || amount.stripTrailingZeros().scale() > 0
                || amount.compareTo(new BigDecimal("9999999999")) > 0) {
            throw new BusinessException("Đơn giá phải là số nguyên từ 0 đến 9.999.999.999 đồng");
        }
        if (input.unit() == null || !Set.of("lần", "cái", "m²").contains(input.unit())) {
            throw new BusinessException("Chọn đơn vị tính");
        }
        if (input.payer() == null || !Set.of("LANDLORD", "TENANT").contains(input.payer())) {
            throw new BusinessException("Chọn bên chịu phí mặc định");
        }

        RepairPrice price = id == null ? new RepairPrice() : find(id);
        price.setCategory(category);
        price.setName(name);
        price.setUnitPrice(amount);
        price.setUnit(input.unit());
        price.setPayer(input.payer());
        if (id == null) price.setActive(true);
        RepairPrice saved = prices.save(price);
        if (actorId != null) {
            activityLogs.log(actorId, id == null ? "CREATE_REPAIR_PRICE" : "UPDATE_REPAIR_PRICE",
                    (id == null ? "Thêm" : "Cập nhật") + " hạng mục sửa chữa #" + saved.getPriceId(), ip);
        }
        return PriceView.from(saved);
    }

    @Transactional
    public PriceView setActive(Integer id, boolean active, Integer actorId, String ip) {
        RepairPrice price = find(id);
        price.setActive(active);
        if (actorId != null) {
            activityLogs.log(actorId, "UPDATE_REPAIR_PRICE_STATUS",
                    (active ? "Mở lại" : "Ngừng dùng") + " hạng mục sửa chữa #" + id, ip);
        }
        return PriceView.from(price);
    }

    @Transactional(readOnly = true)
    public List<PricedItem> snapshot(String category, List<Selection> selections) {
        if (selections == null || selections.isEmpty()) return List.of();
        Set<Integer> ids = new HashSet<>();
        for (Selection selection : selections) {
            if (selection == null || selection.priceId() == null || !ids.add(selection.priceId())) {
                throw new BusinessException("Mỗi hạng mục chỉ được chọn một lần");
            }
        }
        Map<Integer, RepairPrice> available = prices.findAllById(ids).stream()
                .collect(Collectors.toMap(RepairPrice::getPriceId, Function.identity()));
        return selections.stream().map(selection -> {
            RepairPrice p = available.get(selection.priceId());
            if (p == null || !p.isActive() || !Boolean.TRUE.equals(p.getCategory().getIsActive())) {
                throw new BusinessException("Hạng mục đã ngừng dùng. Hãy mở lại bảng giá");
            }
            if (!category.equals(p.getCategory().getCategoryCode())) {
                throw new BusinessException("Chọn các hạng mục trong cùng nhóm sự cố");
            }
            if (selection.unitPrice() == null || p.getUnitPrice().compareTo(selection.unitPrice()) != 0) {
                throw new BusinessException("Đơn giá đã thay đổi. Hãy mở lại bảng giá");
            }
            BigDecimal quantity = selection.quantity();
            if (quantity == null || quantity.signum() <= 0 || quantity.compareTo(BigDecimal.valueOf(1000)) > 0
                    || quantity.stripTrailingZeros().scale() > ("m²".equals(p.getUnit()) ? 2 : 0)) {
                throw new BusinessException("Số lượng không hợp lệ");
            }
            return new PricedItem(p.getPriceId(), p.getName(), p.getUnitPrice(), p.getUnit(), p.getPayer(),
                    quantity, quantity.multiply(p.getUnitPrice()).setScale(0, java.math.RoundingMode.HALF_UP));
        }).toList();
    }

    private RepairPrice find(Integer id) {
        return prices.findById(id).orElseThrow(() -> BusinessException.notFound("Hạng mục sửa chữa"));
    }
}
