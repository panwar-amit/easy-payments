package com.github.panwaramit.easy.wallets.web

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import de.hybris.platform.commercefacades.order.data.OrderData
import de.hybris.platform.commerceservices.customer.CustomerAccountService
import de.hybris.platform.commercewebservicescommons.dto.order.OrderWsDTO
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.servicelayer.dto.converter.Converter as DtoConverter
import de.hybris.platform.store.services.BaseStoreService
import de.hybris.platform.webservicescommons.mapping.DataMapper
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.support.RequestContextUtils

/** The order in the same form in which OCC gives it when it is placed. Guests cannot ask OCC for it later. */
@CompileStatic
class OrderAnswer {

    private static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    @Resource
    CustomerAccountService customerAccountService

    @Resource
    BaseStoreService baseStoreService

    @Resource(name = 'orderConverter')
    DtoConverter<OrderModel, OrderData> orderConverter

    /** @param placed what the checkout says: with an order in it, or without */
    Map<String, Object> complete(Map<String, Object> placed) {
        if (!placed?.get('orderGuid')) {
            return placed
        }
        OrderModel order = customerAccountService.getGuestOrderForGUID(placed.get('orderGuid') as String, baseStoreService.currentBaseStore)
        // It exists only in the web application of OCC
        ServletRequestAttributes current = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()
        DataMapper mapper = RequestContextUtils.findWebApplicationContext(current.request).getBean('dataMapper', DataMapper)
        OrderWsDTO dto = mapper.map(orderConverter.convert(order), OrderWsDTO, 'FULL')
        Map<String, Object> answer = new LinkedHashMap<>(placed)
        answer.put('order', JSON.convertValue(dto, Map))
        return answer
    }
}
