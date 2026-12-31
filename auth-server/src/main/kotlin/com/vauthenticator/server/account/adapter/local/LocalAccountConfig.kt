package com.vauthenticator.server.account.adapter.local

import com.vauthenticator.server.account.domain.AccountFlows
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.PasswordChecker
import com.vauthenticator.server.account.domain.emailverification.VerifyEMailChallenge
import com.vauthenticator.server.account.domain.signup.SignUpUse
import com.vauthenticator.server.login.failedloginlock.FailedLoginLock
import com.vauthenticator.server.password.domain.VAuthenticatorPasswordEncoder
import com.vauthenticator.server.password.domain.changepassword.CompleteMandatoryPasswordChange
import com.vauthenticator.server.password.domain.resetpassword.IssueResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetAccountPassword
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class LocalAccountConfig {

    @Bean
    fun accountHolders(accountRepository: AccountRepository): AccountHolders = LocalAccountHolders(accountRepository)

    @Bean
    fun passwordChecker(
        accountRepository: AccountRepository,
        passwordEncoder: VAuthenticatorPasswordEncoder,
        failedLoginLock: FailedLoginLock
    ): PasswordChecker = LocalPasswordChecker(accountRepository, passwordEncoder, failedLoginLock)

    @Bean
    fun accountFlows(
        signUpUse: SignUpUse,
        issueResetPasswordChallenge: IssueResetPasswordChallenge,
        resetAccountPassword: ResetAccountPassword,
        verifyEMailChallenge: VerifyEMailChallenge,
        completeMandatoryPasswordChange: CompleteMandatoryPasswordChange
    ): AccountFlows = LocalAccountFlows(
        signUpUse,
        issueResetPasswordChallenge,
        resetAccountPassword,
        verifyEMailChallenge,
        completeMandatoryPasswordChange
    )
}
