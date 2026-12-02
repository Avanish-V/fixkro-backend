package com.iotabuild.zippyhand_Admin.jobotp.infrastructure.crypto

import com.iotabuild.zippyhand_Admin.jobotp.config.JobOtpProperties
import com.iotabuild.zippyhand_Admin.jobotp.domain.port.OtpGenerator
import org.springframework.stereotype.Component
import java.security.SecureRandom

@Component
class SecureRandomOtpGenerator(
    private val properties: JobOtpProperties
) : OtpGenerator {

    private val secureRandom = SecureRandom()

    override fun generate(): String {
        val length = properties.length
        require(length == 6) { "OTP length must be 6" }
        return secureRandom.nextInt(1_000_000)
            .toString()
            .padStart(length, '0')
    }
}
