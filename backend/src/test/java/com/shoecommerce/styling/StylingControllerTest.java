package com.shoecommerce.styling;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.shoecommerce.platform.api.ApiExceptionHandler;

class StylingControllerTest {
    @Test
    void rejectsAdditionalRequestDataAndOversizedBodiesBeforeTheService() throws Exception {
        var service = mock(StylingService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new StylingController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
        String url = "/api/v1/storefront/products/" + UUID.randomUUID() + "/styling-check";

        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(post(url).queryParam("prompt", "extra").contentType(MediaType.IMAGE_PNG)
                .content(StylingServiceTest.png(40, 40))).andExpect(status().isBadRequest());
        mvc.perform(post(url).contentType(MediaType.IMAGE_JPEG).content(new byte[StylingImage.MAX_BYTES + 1]))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
